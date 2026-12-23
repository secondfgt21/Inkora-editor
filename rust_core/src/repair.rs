//! Modul Smart Repair / Inpainting (port dari `cleaner.js` baris 115–451 & `repair-ui.js` baris 46–113).
//!
//! ## Kontrak Buffer & Keamanan Memori
//! - Beroperasi secara eksklusif pada buffer **`Straight RGBA8`** (`[R, G, B, A]`,
//!   `4 * width * height` byte, tanpa premultiplied alpha).
//! - Setiap pemanggilan memvalidasi dimensi melalui `checked_mul` dan membatasi ukuran ROI
//!   dengan [`MAX_REPAIR_ROI_PIXELS`] (~3,2 MP batas keras engine; default UI `harvest` `1,9 MP`)
//!   agar bebas integer overflow dan `OutOfMemoryError`.
//! - Seluruh piksel di luar area mask aktif (`todo == 0`) dijamin **0 perubahan** (tidak pernah ditulis).

use crate::cleaner::{extrema_f32, extrema_u8, DetectedBubble, RoiRect};
use crate::colors::{f32_to_u8_clamped, f64_to_u8_clamped, luminance_bt601};
use crate::{validate_rgba_buffer, EngineError};

/// Batas keras piksel maksimum per operasi ROI `repair` di engine Rust (`3.200.000` piksel / ~3,2 MP).
pub const MAX_REPAIR_ROI_PIXELS: usize = 3_200_000;

/// Batas seleksi standar UI `harvest()` pada `repair-ui.js` (`1.900.000` piksel termasuk margin 100 px).
pub const DEFAULT_HARVEST_MAX_PIXELS: usize = 1_900_000;

/// Margin konteks bawaan di sekeliling mask pada `harvest()` (`100` piksel).
pub const DEFAULT_REPAIR_MARGIN_PX: u32 = 100;

/// Empat metode inpainting Smart Repair (`cleaner.js` / `repair-ui.js`).
#[derive(Debug, Clone, Copy, PartialEq, Eq)]
pub enum RepairMethod {
    /// Analisis detail tepi otomatis (`harmonic` + opsional `textureFill` + `bridge`).
    Auto,
    /// Pencocokan patch tekstur & raster titik (`harmonic` guide + `textureFill`).
    Texture,
    /// Penyambungan garis lurus atau pola berulang (`harmonic` + forced `bridge`).
    Line,
    /// Interpolasi harmonik multi-skala murni (`harmonic` saja; juga setara alias `'smooth'` di V1/V2).
    Gradient,
}

impl RepairMethod {
    pub fn from_js_name(name: &str) -> Option<Self> {
        match name {
            "auto" => Some(Self::Auto),
            "texture" => Some(Self::Texture),
            "line" => Some(Self::Line),
            "gradient" | "smooth" => Some(Self::Gradient),
            _ => None,
        }
    }
}

/// Lima mode filter piksel target di dalam sapuan/kotak seleksi (`cleaner.js` baris 411–418).
#[derive(Debug, Clone, Copy, PartialEq, Eq)]
pub enum RepairTargetMode {
    /// `all` — Seluruh piksel yang ditandai mask (`alpha > 60`).
    All,
    /// `outline` — Huruf bertepi putih tertutup beserta isinya.
    OutlineWhite,
    /// `outlineBlack` — Huruf bertepi hitam tertutup beserta isinya.
    OutlineBlack,
    /// `dark` — Teks gelap di atas latar lebih terang.
    Dark,
    /// `light` — Teks terang di atas latar lebih gelap.
    Light,
}

impl RepairTargetMode {
    pub fn from_js_name(name: &str) -> Option<Self> {
        match name {
            "all" => Some(Self::All),
            "outline" => Some(Self::OutlineWhite),
            "outlineBlack" => Some(Self::OutlineBlack),
            "dark" => Some(Self::Dark),
            "light" => Some(Self::Light),
            _ => None,
        }
    }
}

/// Parameter lengkap untuk eksekusi Smart Repair.
#[derive(Debug, Clone, Copy, PartialEq)]
pub struct RepairOptions {
    pub mode: RepairTargetMode,
    pub method: RepairMethod,
    /// Ambang kontras / tepi (`threshold` pada `cleaner.js`).
    pub threshold: f32,
    /// Pelebaran mask dalam piksel (`spread` pada `cleaner.js`, default `0`).
    pub spread: u32,
    /// Penutup celah outline dalam piksel (`seal` pada `cleaner.js`, default `5`).
    pub seal: u32,
    /// Lebar kanvas penuh referensi untuk skala kernel morfologi mode `Dark`/`Light`
    /// (`ctx.canvas.width` pada `cleaner.js` baris 414). Jika `None`, memakai lebar ROI.
    pub reference_canvas_width: Option<u32>,
    /// Batas maksimum piksel ROI (default [`MAX_REPAIR_ROI_PIXELS`]).
    pub max_roi_pixels: usize,
}

impl Default for RepairOptions {
    fn default() -> Self {
        Self {
            mode: RepairTargetMode::All,
            method: RepairMethod::Auto,
            threshold: 42.0,
            spread: 0,
            seal: 5,
            reference_canvas_width: None,
            max_roi_pixels: MAX_REPAIR_ROI_PIXELS,
        }
    }
}

/// Hasil pemulihan ROI beserta offset koordinat sumber penuh.
#[derive(Debug, Clone, Copy, PartialEq, Eq)]
pub struct RepairResult {
    pub roi: RoiRect,
    pub repaired_pixels: usize,
}

/// Ubin mask tinta hasil `DetectedBubble` (atau multi-ubin `bubbles.js` di Fase 2B)
/// untuk digabungkan oleh [`build_auto_ink_roi`].
#[derive(Debug, Clone, Copy)]
pub struct InkMaskTile<'a> {
    pub x: u32,
    pub y: u32,
    pub w: u32,
    pub h: u32,
    pub bits: &'a [u8],
    pub interior: Option<&'a [u8]>,
}

/// Hasil penggabungan mask tinta otomatis (`autoInk` + pemotongan kotak `harvest` dari `repair-ui.js`).
#[derive(Debug, Clone, PartialEq, Eq)]
pub struct AutoInkRoi {
    /// Kotak batas ketat piksel tinta (`minX..maxX`, `minY..maxY`).
    pub ink_bounds: RoiRect,
    /// Kotak kerja ROI yang sudah diperluas dengan `margin` (dipotong ke batas halaman).
    pub roi: RoiRect,
    /// Buffer mask `Straight RGBA8` berukuran `roi.w * roi.h * 4` (`[110, 70, 255, 255]` pada piksel tinta).
    pub mask_rgba: Vec<u8>,
    /// Jumlah piksel tinta aktif di dalam mask.
    pub ink_pixels: usize,
}

/// Port dari `outlineMask(body, light, w, h, threshold, dark, seal)` di `cleaner.js` baris 288–301.
///
/// Menyatukan garis tepi huruf tertutup beserta seluruh bagian dalam huruf menjadi satu mask utuh,
/// tanpa pernah menyentuh piksel di luar `body`.
#[allow(clippy::needless_range_loop)]
pub fn outline_mask(
    body: &[u8],
    light: &[f32],
    w: usize,
    h: usize,
    threshold: f32,
    dark_outline: bool,
    seal: usize,
) -> Vec<u8> {
    let n = w * h;
    debug_assert_eq!(body.len(), n);
    debug_assert_eq!(light.len(), n);

    let mut edge = vec![0u8; n];
    for p in 0..n {
        if body[p] != 0 {
            let hit = if dark_outline {
                light[p] <= threshold
            } else {
                light[p] >= 255.0 - threshold
            };
            if hit {
                edge[p] = 1;
            }
        }
    }

    let dilated = extrema_u8(&edge, w, h, seal, true);
    let closed = extrema_u8(&dilated, w, h, seal, false);

    let mut exterior = vec![0u8; n];
    let mut q = vec![0usize; n];
    let mut head = 0usize;
    let mut tail = 0usize;

    let add = |p: usize, exterior: &mut [u8], q: &mut [usize], tail: &mut usize| {
        if exterior[p] == 0 && closed[p] == 0 {
            exterior[p] = 1;
            q[*tail] = p;
            *tail += 1;
        }
    };

    for p in 0..n {
        if body[p] == 0 || p % w == 0 || p % w == w - 1 || p < w || p >= n - w {
            add(p, &mut exterior, &mut q, &mut tail);
        }
    }

    while head < tail {
        let p = q[head];
        head += 1;
        let x = p % w;
        if x > 0 {
            add(p - 1, &mut exterior, &mut q, &mut tail);
        }
        if x + 1 < w {
            add(p + 1, &mut exterior, &mut q, &mut tail);
        }
        if p >= w {
            add(p - w, &mut exterior, &mut q, &mut tail);
        }
        if p < n - w {
            add(p + w, &mut exterior, &mut q, &mut tail);
        }
    }

    for p in 0..n {
        edge[p] = u8::from(body[p] != 0 && exterior[p] == 0);
    }
    edge
}

/// Port dari `harmonic(d, hole, w, h, indices, count)` di `cleaner.js` baris 306–334.
///
/// Piramida multi-skala sadar-mask yang menyelesaikan persamaan Laplace dari resolusi paling kasar
/// kembali ke kisi piksel asli dengan penyapuan Gauss-Seidel bolak-balik.
fn harmonic(d: &mut [f32], hole: &[u8], w: usize, h: usize, indices: &[usize]) {
    let count = indices.len();
    let a = w.div_ceil(2);
    let b = h.div_ceil(2);

    if a.min(b) > 1 && count > 3 {
        let mut low = vec![0.0_f32; 4 * a * b];
        let mut missing = vec![0u8; a * b];
        let mut list = Vec::with_capacity(a * b / 4);

        for y in (0..h).step_by(2) {
            for x in (0..w).step_by(2) {
                let p = y * w + x;
                let q = (y >> 1) * a + (x >> 1);
                let mut known_n = 0u32;

                for j in 0..2 {
                    if y + j >= h {
                        break;
                    }
                    for i in 0..2 {
                        if x + i >= w {
                            break;
                        }
                        let t = p + j * w + i;
                        if hole[t] != 0 {
                            continue;
                        }
                        for k in 0..4 {
                            low[q * 4 + k] += d[t * 4 + k];
                        }
                        known_n += 1;
                    }
                }

                if known_n > 0 {
                    let inv = 1.0 / (known_n as f32);
                    for k in 0..4 {
                        low[q * 4 + k] *= inv;
                    }
                } else {
                    missing[q] = 1;
                    list.push(q);
                }
            }
        }

        if !list.is_empty() {
            harmonic(&mut low, &missing, a, b, &list);
        }

        for &p in indices {
            let x = p % w;
            let y = p / w;
            let u = x >> 1;
            let v = y >> 1;
            let dx: isize = if (x & 1) != 0 {
                if u + 1 < a { 1 } else { 0 }
            } else if u > 0 {
                -1
            } else {
                0
            };
            let dy: isize = if (y & 1) != 0 {
                if v + 1 < b { a as isize } else { 0 }
            } else if v > 0 {
                -(a as isize)
            } else {
                0
            };
            let q = (v * a + u) as isize;
            let q0 = (q as usize) * 4;
            let qx = ((q + dx) as usize) * 4;
            let qy = ((q + dy) as usize) * 4;
            let qxy = ((q + dx + dy) as usize) * 4;

            for k in 0..4 {
                d[4 * p + k] =
                    (9.0 * low[q0 + k] + 3.0 * low[qx + k] + 3.0 * low[qy + k] + low[qxy + k])
                        * 0.0625;
            }
        }
    }

    let cycles = if count < 1000 {
        34
    } else if count < 30_000 {
        18
    } else {
        10
    };

    for sweep in 0..cycles {
        let reverse = sweep % 2 != 0;
        for j in 0..count {
            let p = indices[if reverse { count - 1 - j } else { j }];
            let col = p % w;
            let l = if col > 0 { 4 * p - 4 } else { 4 * p };
            let r = if col + 1 == w { 4 * p } else { 4 * p + 4 };
            let t = if p < w { 4 * p } else { 4 * (p - w) };
            let b_idx = if p >= w * (h - 1) { 4 * p } else { 4 * (p + w) };

            for k in 0..4 {
                d[4 * p + k] = 0.25 * (d[l + k] + d[r + k] + d[t + k] + d[b_idx + k]);
            }
        }
    }
}

/// Port dari `hasDetail(hole, light, w, h, order, count)` di `cleaner.js` baris 335–345.
fn has_detail(hole: &[u8], light: &[f32], w: usize, h: usize, order: &[usize]) -> bool {
    if w <= 4 || h <= 4 {
        return false;
    }
    let mut edge = 0usize;
    let mut n = 0usize;
    let dirs = [1_isize, -1_isize, w as isize, -(w as isize)];

    for &p in order {
        let x = p % w;
        let y = p / w;
        if y < 2 || y + 2 >= h || x < 2 || x + 2 >= w {
            continue;
        }
        let pi = p as isize;
        for &v in &dirs {
            let p1 = (pi + v) as usize;
            let p2 = (pi + 2 * v) as usize;
            if hole[p1] != 0 || hole[p2] != 0 {
                continue;
            }
            n += 1;
            if (light[p1] - light[p2]).abs() > 7.0 {
                edge += 1;
            }
        }
    }
    n > 0 && (edge as f64) >= 3.0_f64.max((n as f64) * 0.027)
}

/// Port dari `textureFill(d, w, h, hole, light, order, count, guide, method)`
/// di `cleaner.js` baris 115–284.
#[allow(clippy::too_many_arguments, clippy::manual_is_multiple_of)]
fn texture_fill(
    d: &mut [u8],
    w: usize,
    h: usize,
    hole: &[u8],
    light: &mut [f32],
    order: &[usize],
    guide: &[f32],
    method: RepairMethod,
) {
    let count = order.len();
    let n = w * h;
    let mut filled = vec![0u8; n];
    let mut flow = vec![0_isize; n];
    let mut valid = vec![0u8; n];

    let stride = w + 1;
    let mut integral = vec![0u32; stride * (h + 1)];
    for y in 0..h {
        let mut row = 0u32;
        for x in 0..w {
            let p = y * w + x;
            let k = (y + 1) * stride + x + 1;
            if hole[p] != 0 {
                row += 1;
                light[p] = 0.0;
            }
            integral[k] = integral[k - stride] + row;
        }
    }

    let half: isize = if count > 110_000 {
        8
    } else if count > 35_000 {
        6
    } else {
        4
    };
    let rad: isize = half + 6;
    let rad_u = rad as usize;
    let span = 2 * rad_u + 1;
    if span >= w || span >= h {
        return;
    }

    let mut donors = Vec::new();
    for y in rad_u..(h - rad_u) {
        for x in rad_u..(w - rad_u) {
            let p = y * w + x;
            let t = (y - rad_u) * stride + (x - rad_u);
            if integral[t] + integral[t + span * stride + span]
                == integral[t + span] + integral[t + span * stride]
            {
                valid[p] = 1;
                donors.push(p);
            }
        }
    }
    if donors.is_empty() {
        return;
    }

    let mut scratch = vec![0_isize; span * span];
    let mut weight = vec![0.0_f32; span * span];
    const SHORTLIST: usize = 18;
    let mut sc = [f64::INFINITY; SHORTLIST];
    let mut candidates = [0usize; SHORTLIST];
    let mut visited = vec![0u32; n];
    let mut indices = [0_isize; 36];

    // PRNG LCG deterministik identik `cleaner.js` baris 141–142.
    let mut seed: u32 = 6589;
    let mut rand = || -> f64 {
        seed = seed.wrapping_mul(1_664_525).wrapping_add(1_013_904_223);
        (seed as f64) / 4_294_967_296.0
    };

    let mut pass: u32 = 0;
    // Buffer kecil untuk menjaga urutan penyisipan `votes` (setara `new Map()` di JS) tanpa alokasi per piksel.
    let mut votes: Vec<(isize, u32)> = Vec::with_capacity(64);

    for &center in order {
        if filled[center] != 0 {
            continue;
        }
        let cx = (center % w) as isize;
        let cy = (center / w) as isize;

        let mut pts = 0usize;
        let mut lo = 256.0_f32;
        let mut hi = -1.0_f32;
        let mut ws = 0.0_f64;
        votes.clear();

        let j_min = (-rad).max(-cy);
        let j_max = rad.min(h as isize - cy - 1);
        let i_min = (-rad).max(-cx);
        let i_max = rad.min(w as isize - cx - 1);

        for j in j_min..=j_max {
            for i in i_min..=i_max {
                let off = j * (w as isize) + i;
                let p = (center as isize + off) as usize;
                if hole[p] != 0 && filled[p] == 0 {
                    continue;
                }
                let base_w = if hole[p] != 0 { 0.50_f32 } else { 1.0_f32 };
                let dist_norm = (i.abs().max(j.abs()) as f32) / (rad as f32);
                let wt = base_w * (1.45 - 0.8 * dist_norm);
                scratch[pts] = off;
                weight[pts] = wt;
                pts += 1;
                ws += wt as f64;
                lo = lo.min(light[p]);
                hi = hi.max(light[p]);

                let fl = flow[p];
                if fl != 0 {
                    if let Some(entry) = votes.iter_mut().find(|v| v.0 == fl) {
                        entry.1 += 1;
                    } else {
                        votes.push((fl, 1));
                    }
                }
            }
        }

        let mut best: Option<usize> = None;
        let mut bias = [0.0_f64; 3];
        let mut cost = f64::INFINITY;
        let min_contrast = if method == RepairMethod::Texture {
            2.0
        } else {
            10.0
        };

        if pts > 5 && (hi - lo) >= min_contrast {
            pass = pass.wrapping_add(1);
            sc.fill(f64::INFINITY);
            let mut limit = f64::INFINITY;
            let fast_n = indices.len().min(pts);

            for (j, slot) in indices.iter_mut().enumerate().take(fast_n) {
                let idx = (((j as f64 + 0.15 + 0.7 * rand()) * (pts as f64)) / (fast_n as f64))
                    .floor() as usize;
                *slot = scratch[idx.min(pts - 1)];
            }

            let inspect = |q_signed: isize,
                           visited: &mut [u32],
                           sc: &mut [f64; SHORTLIST],
                           candidates: &mut [usize; SHORTLIST],
                           limit: &mut f64| {
                if q_signed < 0 || (q_signed as usize) >= n {
                    return;
                }
                let q = q_signed as usize;
                if valid[q] == 0 || visited[q] == pass {
                    return;
                }
                visited[q] = pass;
                let dx = ((q % w) as isize - cx) as f64;
                let dy = ((q / w) as isize - cy) as f64;
                let mut sum = 0.0_f64;
                let mut sq = 0.0_f64;
                for &off in indices.iter().take(fast_n) {
                    let v = (light[(center as isize + off) as usize]
                        - light[(q_signed + off) as usize]) as f64;
                    sum += v;
                    sq += v * v;
                }
                let fn_f = fast_n as f64;
                let score = (sq - 0.89 * sum * sum / fn_f) / fn_f + 0.0018 * (dx * dx + dy * dy);
                if score >= *limit {
                    return;
                }
                let mut k = SHORTLIST - 1;
                while k > 0 && score < sc[k - 1] {
                    sc[k] = sc[k - 1];
                    candidates[k] = candidates[k - 1];
                    k -= 1;
                }
                sc[k] = score;
                candidates[k] = q;
                *limit = sc[SHORTLIST - 1];
            };

            for &(shift, _) in &votes {
                let q = center as isize + shift;
                inspect(q, &mut visited, &mut sc, &mut candidates, &mut limit);
                for yy in -1..=1_isize {
                    for xx in -1..=1_isize {
                        inspect(
                            q + xx + yy * (w as isize),
                            &mut visited,
                            &mut sc,
                            &mut candidates,
                            &mut limit,
                        );
                    }
                }
            }

            let search_radius: isize = if count < 24_000 {
                44
            } else if count < 90_000 {
                31
            } else {
                19
            };
            let step: usize = if count < 35_000 {
                1
            } else if count < 120_000 {
                2
            } else {
                3
            };

            let y_lo = rad.max(cy - search_radius) as usize;
            let y_hi = (h as isize - rad - 1).min(cy + search_radius) as usize;
            let x_lo = rad.max(cx - search_radius) as usize;
            let x_hi = (w as isize - rad - 1).min(cx + search_radius) as usize;

            if y_lo <= y_hi && x_lo <= x_hi {
                for y in (y_lo..=y_hi).step_by(step) {
                    for x in (x_lo..=x_hi).step_by(step) {
                        inspect(
                            (y * w + x) as isize,
                            &mut visited,
                            &mut sc,
                            &mut candidates,
                            &mut limit,
                        );
                    }
                }
            }

            let rounds = if count > 65_000 { 130 } else { 440 };
            for _ in 0..rounds {
                let pick = ((rand() * (donors.len() as f64)).floor() as usize).min(donors.len() - 1);
                inspect(
                    donors[pick] as isize,
                    &mut visited,
                    &mut sc,
                    &mut candidates,
                    &mut limit,
                );
            }

            let seeds: [usize; 6] = [
                candidates[0],
                candidates[1],
                candidates[2],
                candidates[3],
                candidates[4],
                candidates[5],
            ];
            for q in seeds {
                if q != 0 {
                    for j in -2..=2_isize {
                        for i in -2..=2_isize {
                            inspect(
                                q as isize + j * (w as isize) + i,
                                &mut visited,
                                &mut sc,
                                &mut candidates,
                                &mut limit,
                            );
                        }
                    }
                }
            }

            for k in 0..SHORTLIST {
                if !sc[k].is_finite() {
                    break;
                }
                let q = candidates[k];
                let mut sum = 0.0_f64;
                let mut err = 0.0_f64;
                let mut dr = 0.0_f64;
                let mut dg = 0.0_f64;
                let mut db = 0.0_f64;

                for j in 0..pts {
                    let off = scratch[j];
                    let a = (center as isize + off) as usize;
                    let b = (q as isize + off) as usize;
                    let wt = weight[j] as f64;
                    let dl = (light[a] - light[b]) as f64;
                    sum += dl * wt;
                    err += dl * dl * wt;
                    dr += ((d[a * 4] as f64) - (d[b * 4] as f64)) * wt;
                    dg += ((d[a * 4 + 1] as f64) - (d[b * 4 + 1] as f64)) * wt;
                    db += ((d[a * 4 + 2] as f64) - (d[b * 4 + 2] as f64)) * wt;
                }

                dr /= ws;
                dg /= ws;
                db /= ws;
                sum /= ws;

                let dx = ((q % w) as isize - cx) as f64;
                let dy = ((q / w) as isize - cy) as f64;
                let shift_cand = q as isize - center as isize;
                let vote_count = votes
                    .iter()
                    .find(|v| v.0 == shift_cand)
                    .map_or(0, |v| v.1) as f64;
                let consensus = vote_count / (pts as f64);

                let score = (err / ws - 0.98 * sum * sum
                    + 0.025 * (dr * dr + dg * dg + db * db)
                    + 0.0012 * (dx * dx + dy * dy))
                    * (1.0 - 0.48 * consensus);

                if score < cost {
                    cost = score;
                    best = Some(q);
                    bias = [dr, dg, db];
                }
            }
        }

        let transfer: isize = best.map_or(0, |b_idx| b_idx as isize - center as isize);
        let mix: f64 = if method == RepairMethod::Texture {
            1.0
        } else {
            (((hi - lo - 9.0) / 14.0) as f64).clamp(0.0, 1.0)
        };

        let hj_min = (-half).max(-cy);
        let hj_max = half.min(h as isize - cy - 1);
        let hi_min = (-half).max(-cx);
        let hi_max = half.min(w as isize - cx - 1);

        for j in hj_min..=hj_max {
            for i in hi_min..=hi_max {
                let p = (center as isize + j * (w as isize) + i) as usize;
                if hole[p] == 0 || filled[p] != 0 {
                    continue;
                }
                let idx = p * 4;
                if transfer != 0 {
                    let from = ((p as isize + transfer) as usize) * 4;
                    for k in 0..3 {
                        let v = (d[from + k] as f64) + bias[k].clamp(-36.0, 36.0) * 0.93;
                        let blended = v * mix + (1.0 - mix) * (guide[idx + k] as f64);
                        d[idx + k] = f64_to_u8_clamped(blended);
                    }
                    d[idx + 3] = d[from + 3];
                    flow[p] = transfer;
                }
                filled[p] = 1;
                light[p] = luminance_bt601(d[idx], d[idx + 1], d[idx + 2]);
            }
        }
    }

    // Rekonsiliasi sambungan (seam blending) pada patch yang saling bertumpuk.
    if count == 0 || count > 130_000 {
        return;
    }
    let spacing = if count > 48_000 { 6 } else { 3 };
    let mut pts_list = Vec::new();
    for &p in order {
        if (p % w) % spacing == 0 && (p / w) % spacing == 0 {
            pts_list.push(p);
        }
    }

    let mut sum_rgb = vec![0.0_f32; n * 4];
    let mut trials = [0usize; 64];
    let r_seam = half + 3;
    let r_seam_u = r_seam as usize;

    for iter in 0..2 {
        sum_rgb.fill(0.0);
        for &center in &pts_list {
            let x = center % w;
            let y = center / w;
            if x < r_seam_u || y < r_seam_u || x + r_seam_u >= w || y + r_seam_u >= h {
                continue;
            }

            let mut t = 0usize;
            let mut wt = 0.0_f64;
            let mut slots = 0usize;
            let mut best = f64::INFINITY;
            let mut bq = 0usize;
            let mut br = 0.0_f64;
            let mut bg = 0.0_f64;
            let mut bb = 0.0_f64;
            pass = pass.wrapping_add(1);

            for j in -r_seam..=r_seam {
                for i in -r_seam..=r_seam {
                    let k = j * (w as isize) + i;
                    let p = (center as isize + k) as usize;
                    if flow[p] != 0 && slots < trials.len() {
                        let q_signed = center as isize + flow[p];
                        if q_signed >= 0 && (q_signed as usize) < n {
                            let q = q_signed as usize;
                            if valid[q] != 0 && visited[q] != pass {
                                visited[q] = pass;
                                trials[slots] = q;
                                slots += 1;
                            }
                        }
                    }
                    if (i + j) % 2 != 0 {
                        continue;
                    }
                    let a_w = if hole[p] != 0 {
                        if iter != 0 { 0.44_f32 } else { 0.23_f32 }
                    } else {
                        1.0_f32
                    };
                    scratch[t] = k;
                    weight[t] = a_w;
                    t += 1;
                    wt += a_w as f64;
                }
            }

            if slots == 0 {
                continue;
            }

            for &trial_q in trials.iter().take(slots) {
                let shift = trial_q as isize - center as isize;
                for j in -1..=1_isize {
                    for i in -1..=1_isize {
                        let q_signed = center as isize + shift + j * (w as isize) + i;
                        if q_signed < 0 || (q_signed as usize) >= n {
                            continue;
                        }
                        let q = q_signed as usize;
                        if valid[q] == 0 {
                            continue;
                        }
                        let mut dr = 0.0_f64;
                        let mut dg = 0.0_f64;
                        let mut db = 0.0_f64;
                        let mut sd = 0.0_f64;
                        let mut sq = 0.0_f64;

                        for a in 0..t {
                            let off = scratch[a];
                            let p1 = (center as isize + off) as usize;
                            let p2 = (q as isize + off) as usize;
                            let v = (light[p1] - light[p2]) as f64;
                            let b_w = weight[a] as f64;
                            sd += b_w * v;
                            sq += b_w * v * v;
                            dr += b_w * ((d[p1 * 4] as f64) - (d[p2 * 4] as f64));
                            dg += b_w * ((d[p1 * 4 + 1] as f64) - (d[p2 * 4 + 1] as f64));
                            db += b_w * ((d[p1 * 4 + 2] as f64) - (d[p2 * 4 + 2] as f64));
                        }

                        sd /= wt;
                        dr /= wt;
                        dg /= wt;
                        db /= wt;
                        let cost = sq / wt - 0.96 * sd * sd + 0.02 * (dr * dr + dg * dg + db * db);
                        if cost < best {
                            best = cost;
                            bq = q;
                            br = dr;
                            bg = dg;
                            bb = db;
                        }
                    }
                }
            }

            if bq == 0 {
                continue;
            }
            flow[center] = bq as isize - center as isize;
            let norm = (1.0 / (36.0 + best).powf(0.9)) as f32;

            for j in -r_seam..=r_seam {
                for i in -r_seam..=r_seam {
                    let off = j * (w as isize) + i;
                    let p = (center as isize + off) as usize;
                    if hole[p] == 0 {
                        continue;
                    }
                    let k = p * 4;
                    let a = ((bq as isize + off) as usize) * 4;
                    let g = norm * ((r_seam + 1 - i.abs()) as f32) * ((r_seam + 1 - j.abs()) as f32);
                    sum_rgb[k] += ((d[a] as f32) + (br as f32) * 0.86) * g;
                    sum_rgb[k + 1] += ((d[a + 1] as f32) + (bg as f32) * 0.86) * g;
                    sum_rgb[k + 2] += ((d[a + 2] as f32) + (bb as f32) * 0.86) * g;
                    sum_rgb[k + 3] += g;
                }
            }
        }

        let blend: f32 = if method == RepairMethod::Texture {
            0.5
        } else {
            0.8
        };
        for &p in order {
            let k = p * 4;
            let alpha = sum_rgb[k + 3];
            if alpha <= 0.0 {
                continue;
            }
            for ch in 0..3 {
                let v = (d[k + ch] as f32) * (1.0 - blend) + blend * sum_rgb[k + ch] / alpha;
                d[k + ch] = f32_to_u8_clamped(v);
            }
            light[p] = luminance_bt601(d[k], d[k + 1], d[k + 2]);
        }
    }
}

/// Port dari `bridge(d, w, h, hole, L, order, count, force)` di `cleaner.js` baris 350–399.
///
/// Mencari vektor translasi periodik/lurus pada cincin piksel terlihat di kedua sisi seleksi
/// dan menghubungkan sinar piksel yang sewarna di seberang lubang mask.
fn bridge(
    d: &mut [u8],
    w: usize,
    h: usize,
    hole: &[u8],
    light: &[f32],
    order: &[usize],
    force: bool,
) -> usize {
    let n = w * h;
    if w < 3 || h < 3 || n <= 2 * w + 2 {
        return 0;
    }

    const REACH: isize = 18;
    let ring = extrema_u8(hole, w, h, REACH as usize, true);
    let mut edge = Vec::new();

    for i in (w + 1)..(n - w - 1) {
        let x = i % w;
        if ring[i] == 0
            || hole[i] != 0
            || hole[i - 1] != 0
            || hole[i + 1] != 0
            || hole[i - w] != 0
            || hole[i + w] != 0
            || x < 1
            || x == w - 1
        {
            continue;
        }
        let c0 = (light[i - 1] - light[i]).abs();
        let c1 = (light[i + 1] - light[i]).abs();
        let c2 = (light[i - w] - light[i]).abs();
        let c3 = (light[i + w] - light[i]).abs();
        let contrast = c0.max(c1).max(c2).max(c3);
        if contrast > 14.0 {
            edge.push(i);
        }
    }

    if edge.len() < 14 {
        return 0;
    }

    let mut chosen: Option<(isize, isize)> = None;
    let mut best_score = f64::INFINITY;
    let step = 1.max(edge.len() / 620);
    let min_matches = (edge.len() as f64) / (step as f64) * 0.85;

    for dy in 0..=REACH {
        let dx_start = if dy != 0 { -REACH } else { 1 };
        for dx in dx_start..=REACH {
            let length = ((dx * dx + dy * dy) as f64).sqrt();
            if length > (REACH as f64) || dx.unsigned_abs() >= w || (dy as usize) >= h {
                continue;
            }
            let shift = dy * (w as isize) + dx;
            if shift <= 0 {
                continue;
            }

            let mut sum = 0.0_f64;
            let mut m = 0usize;
            for j in (0..edge.len()).step_by(step) {
                let p = edge[j] as isize;
                let x = (edge[j] % w) as isize;
                for s in [-1_isize, 1_isize] {
                    let q = p + s * shift;
                    let qx = x + s * dx;
                    if q < 0
                        || (q as usize) >= n
                        || hole[q as usize] != 0
                        || qx < 0
                        || (qx as usize) >= w
                    {
                        continue;
                    }
                    let diff = (light[p as usize] - light[q as usize]).abs() as f64;
                    sum += 85.0_f64.min(diff);
                    m += 1;
                }
            }

            if (m as f64) < min_matches {
                continue;
            }
            let loss = sum / (m as f64) + length * 0.16;
            if loss < best_score {
                best_score = loss;
                chosen = Some((shift, dx));
            }
        }
    }

    let max_allowed_score = if force { 24.0 } else { 4.3 };
    let Some((shift, dx)) = chosen else {
        return 0;
    };
    if best_score > max_allowed_score {
        return 0;
    }

    let limit: u8 = if force { 46 } else { 15 };
    let mut done = 0usize;

    for &p_u in order {
        let p = p_u as isize;
        let x = (p_u % w) as isize;
        let start = p - shift;
        let sx = x - dx;
        if start < 0 || sx < 0 || (sx as usize) >= w || hole[start as usize] != 0 {
            continue;
        }

        let mut end = p + shift;
        let mut z = x + dx;
        while end >= 0
            && (end as usize) < n
            && z >= 0
            && (z as usize) < w
            && hole[end as usize] != 0
        {
            end += shift;
            z += dx;
        }
        if end < 0 || (end as usize) >= n || z < 0 || (z as usize) >= w {
            continue;
        }

        let start_u = start as usize;
        let end_u = end as usize;
        let mut max_diff = 0u8;
        for c in 0..3 {
            max_diff = max_diff.max(d[4 * start_u + c].abs_diff(d[4 * end_u + c]));
        }
        if max_diff > limit {
            continue;
        }

        let denom = (end - start) as f64;
        let mut j = p;
        while j < end {
            let a = ((j - start) as f64) / denom;
            let ju = j as usize;
            for k in 0..4 {
                let val = (d[4 * start_u + k] as f64) * (1.0 - a) + (d[4 * end_u + k] as f64) * a;
                d[4 * ju + k] = f64_to_u8_clamped(val);
            }
            done += 1;
            j += shift;
        }
    }

    done
}

/// Inti `repair()` pada potongan ROI `Straight RGBA8` dengan mask alpha 1-byte per piksel
/// (`mask_alpha[i] > 60` dianggap tertandai `body = 1`).
///
/// Mengembalikan jumlah piksel mask yang dipulihkan (`0` jika mask kosong atau menutupi 100% ROI).
pub fn repair_roi_with_alpha_mask(
    roi_rgba: &mut [u8],
    mask_alpha: &[u8],
    roi_w: u32,
    roi_h: u32,
    options: &RepairOptions,
) -> Result<usize, EngineError> {
    repair_roi_with_alpha_mask_cancellable(roi_rgba, mask_alpha, roi_w, roi_h, options, None)
}

/// Varian [`repair_roi_with_alpha_mask`] dengan dukungan pembatalan kooperatif (`AtomicBool`).
/// Jika dibatalkan sebelum selesai, `roi_rgba` tidak dimutasi sebagian (`Err(EngineError::Cancelled)`).
pub fn repair_roi_with_alpha_mask_cancellable(
    roi_rgba: &mut [u8],
    mask_alpha: &[u8],
    roi_w: u32,
    roi_h: u32,
    options: &RepairOptions,
    cancel: Option<&std::sync::atomic::AtomicBool>,
) -> Result<usize, EngineError> {
    crate::batch::check_cancel(cancel)?;
    let cap = options.max_roi_pixels.min(MAX_REPAIR_ROI_PIXELS);
    let n = validate_rgba_buffer(roi_rgba.len(), roi_w, roi_h, Some(cap))?;
    if mask_alpha.len() != n {
        return Err(EngineError::BufferLengthMismatch);
    }

    let w = roi_w as usize;
    let h = roi_h as usize;
    let mut body = vec![0u8; n];
    let mut light = vec![0.0_f32; n];

    for i in 0..n {
        let k = i * 4;
        body[i] = u8::from(mask_alpha[i] > 60);
        light[i] = luminance_bt601(roi_rgba[k], roi_rgba[k + 1], roi_rgba[k + 2]);
    }

    let marked: Vec<u8> = match options.mode {
        RepairTargetMode::All => body,
        RepairTargetMode::OutlineWhite => outline_mask(
            &body,
            &light,
            w,
            h,
            options.threshold,
            false,
            options.seal as usize,
        ),
        RepairTargetMode::OutlineBlack => outline_mask(
            &body,
            &light,
            w,
            h,
            options.threshold,
            true,
            options.seal as usize,
        ),
        RepairTargetMode::Dark | RepairTargetMode::Light => {
            let ref_w = options.reference_canvas_width.unwrap_or(roi_w) as f64;
            let s = (ref_w / 100.0).round().clamp(4.0, 32.0) as usize;
            let is_dark = options.mode == RepairTargetMode::Dark;
            let pass1 = extrema_f32(&light, w, h, s, is_dark);
            let closed = extrema_f32(&pass1, w, h, s, !is_dark);
            let mut m = vec![0u8; n];
            for i in 0..n {
                if body[i] != 0 {
                    let diff = if is_dark {
                        closed[i] - light[i]
                    } else {
                        light[i] - closed[i]
                    };
                    if diff > options.threshold {
                        m[i] = 1;
                    }
                }
            }
            m
        }
    };

    let todo = if options.spread > 0 {
        extrema_u8(&marked, w, h, options.spread as usize, true)
    } else {
        marked
    };

    let mut count = 0usize;
    let mut dist = vec![0u32; n];
    for i in 0..n {
        if todo[i] != 0 {
            dist[i] = u32::MAX;
            count += 1;
        }
    }
    if count == 0 || count == n {
        return Ok(0);
    }

    let mut q = vec![0usize; count];
    let mut head = 0usize;
    let mut tail = 0usize;

    fn around_8(p: usize, w: usize, h: usize, mut cb: impl FnMut(usize)) {
        let px = (p % w) as isize;
        let py = (p / w) as isize;
        for dy in -1..=1_isize {
            for dx in -1..=1_isize {
                if dx == 0 && dy == 0 {
                    continue;
                }
                let nx = px + dx;
                let ny = py + dy;
                if nx >= 0 && ny >= 0 && (nx as usize) < w && (ny as usize) < h {
                    cb((ny as usize) * w + (nx as usize));
                }
            }
        }
    }

    for i in 0..n {
        if todo[i] != 0 {
            let mut is_edge = false;
            around_8(i, w, h, |nb| {
                if todo[nb] == 0 {
                    is_edge = true;
                }
            });
            if is_edge {
                dist[i] = 1;
                q[tail] = i;
                tail += 1;
            }
        }
    }

    while head < tail {
        let p = q[head];
        head += 1;
        let z = dist[p];
        around_8(p, w, h, |nb| {
            if dist[nb] == u32::MAX {
                dist[nb] = z + 1;
                q[tail] = nb;
                tail += 1;
            }
        });
    }

    let order = &q[..tail];
    crate::batch::check_cancel(cancel)?;
    let mut buf: Vec<f32> = roi_rgba.iter().map(|&b| b as f32).collect();
    harmonic(&mut buf, &todo, w, h, order);
    crate::batch::check_cancel(cancel)?;

    let mut work = if cancel.is_some() {
        roi_rgba.to_vec()
    } else {
        Vec::new()
    };
    let target: &mut [u8] = if cancel.is_some() {
        &mut work
    } else {
        roi_rgba
    };

    for &p in order {
        let base = p * 4;
        for k in 0..4 {
            target[base + k] = f32_to_u8_clamped(buf[base + k]);
        }
    }

    let detail = options.method == RepairMethod::Auto && has_detail(&todo, &light, w, h, order);
    crate::batch::check_cancel(cancel)?;
    if options.method == RepairMethod::Texture || detail {
        texture_fill(
            target,
            w,
            h,
            &todo,
            &mut light,
            order,
            &buf,
            options.method,
        );
        crate::batch::check_cancel(cancel)?;
    }
    if options.method == RepairMethod::Line || options.method == RepairMethod::Auto {
        bridge(
            target,
            w,
            h,
            &todo,
            &light,
            order,
            options.method == RepairMethod::Line,
        );
        crate::batch::check_cancel(cancel)?;
    }

    if cancel.is_some() {
        roi_rgba.copy_from_slice(&work);
    }

    Ok(count)
}

/// Port langsung dari `Cleaner.repair(ctx, mask, rect, mode, threshold, spread, method, seal)`
/// untuk potongan ROI `Straight RGBA8` dan `mask_rgba` (`4 * roi_w * roi_h` byte, membaca kanal Alpha).
pub fn repair_roi_rgba_in_place(
    roi_rgba: &mut [u8],
    mask_rgba: &[u8],
    roi_w: u32,
    roi_h: u32,
    options: &RepairOptions,
) -> Result<usize, EngineError> {
    repair_roi_rgba_in_place_cancellable(roi_rgba, mask_rgba, roi_w, roi_h, options, None)
}

/// Varian [`repair_roi_rgba_in_place`] dengan dukungan pembatalan kooperatif (`AtomicBool`).
pub fn repair_roi_rgba_in_place_cancellable(
    roi_rgba: &mut [u8],
    mask_rgba: &[u8],
    roi_w: u32,
    roi_h: u32,
    options: &RepairOptions,
    cancel: Option<&std::sync::atomic::AtomicBool>,
) -> Result<usize, EngineError> {
    crate::batch::check_cancel(cancel)?;
    let cap = options.max_roi_pixels.min(MAX_REPAIR_ROI_PIXELS);
    let n = validate_rgba_buffer(roi_rgba.len(), roi_w, roi_h, Some(cap))?;
    if mask_rgba.len() != n * 4 {
        return Err(EngineError::BufferLengthMismatch);
    }
    let mut alpha = vec![0u8; n];
    for i in 0..n {
        alpha[i] = mask_rgba[i * 4 + 3];
    }
    repair_roi_with_alpha_mask_cancellable(roi_rgba, &alpha, roi_w, roi_h, options, cancel)
}

/// Menjalankan Smart Repair pada sub-kotak `roi` dari gambar halaman penuh `Straight RGBA8`,
/// hanya menyalin balik piksel di dalam `roi`, dan mengembalikan [`RepairResult`] beserta offset `roi`.
pub fn repair_subrect_in_full_image(
    full_rgba: &mut [u8],
    full_mask_rgba: &[u8],
    full_w: u32,
    full_h: u32,
    roi: RoiRect,
    options: &RepairOptions,
) -> Result<RepairResult, EngineError> {
    repair_subrect_in_full_image_cancellable(
        full_rgba,
        full_mask_rgba,
        full_w,
        full_h,
        roi,
        options,
        None,
    )
}

/// Varian [`repair_subrect_in_full_image`] dengan dukungan pembatalan kooperatif (`AtomicBool`).
pub fn repair_subrect_in_full_image_cancellable(
    full_rgba: &mut [u8],
    full_mask_rgba: &[u8],
    full_w: u32,
    full_h: u32,
    roi: RoiRect,
    options: &RepairOptions,
    cancel: Option<&std::sync::atomic::AtomicBool>,
) -> Result<RepairResult, EngineError> {
    crate::batch::check_cancel(cancel)?;
    let full_n = validate_rgba_buffer(full_rgba.len(), full_w, full_h, None)?;
    if full_mask_rgba.len() != full_n * 4 {
        return Err(EngineError::BufferLengthMismatch);
    }
    if roi.w == 0 || roi.h == 0 {
        return Err(EngineError::InvalidDimensions);
    }
    if !roi.fits_within(full_w, full_h) {
        return Err(EngineError::RoiOutOfBounds);
    }

    let cap = options.max_roi_pixels.min(MAX_REPAIR_ROI_PIXELS);
    let roi_n = roi.pixel_count().ok_or(EngineError::InvalidDimensions)?;
    if roi_n > cap {
        return Err(EngineError::RoiTooLarge);
    }

    let fw = full_w as usize;
    let rw = roi.w as usize;
    let rh = roi.h as usize;
    let ox = roi.x as usize;
    let oy = roi.y as usize;

    let mut crop_rgba = vec![0u8; roi_n * 4];
    let mut crop_alpha = vec![0u8; roi_n];

    for ry in 0..rh {
        let src_px = (oy + ry) * fw + ox;
        let dst_px = ry * rw;
        crop_rgba[dst_px * 4..(dst_px + rw) * 4]
            .copy_from_slice(&full_rgba[src_px * 4..(src_px + rw) * 4]);
        for rx in 0..rw {
            crop_alpha[dst_px + rx] = full_mask_rgba[(src_px + rx) * 4 + 3];
        }
    }

    let mut local_opts = *options;
    if local_opts.reference_canvas_width.is_none() {
        local_opts.reference_canvas_width = Some(full_w);
    }

    let repaired = repair_roi_with_alpha_mask_cancellable(
        &mut crop_rgba,
        &crop_alpha,
        roi.w,
        roi.h,
        &local_opts,
        cancel,
    )?;
    if repaired > 0 {
        for ry in 0..rh {
            let src_px = ry * rw;
            let dst_px = (oy + ry) * fw + ox;
            for rx in 0..rw {
                // Salin kembali hanya jika piksel berpotensi masuk area mask/spread;
                // karena `crop_rgba` sendiri 0 perubahan di luar `todo`, menyalin baris ROI pun
                // menjamin 0 perubahan di luar mask.
                let s = (src_px + rx) * 4;
                let d = (dst_px + rx) * 4;
                full_rgba[d..d + 4].copy_from_slice(&crop_rgba[s..s + 4]);
            }
        }
    }

    Ok(RepairResult {
        roi,
        repaired_pixels: repaired,
    })
}

/// Port dari `autoInk(b, sink)` + perhitungan kotak `harvest()` di `repair-ui.js` baris 54–106.
///
/// Menggabungkan satu atau lebih ubin mask tinta ke dalam satu kotak ROI kerja dengan `margin`
/// piksel di sekeliling tinta (dipotong ke `(0..full_w, 0..full_h)`).
pub fn build_auto_ink_roi(
    full_w: u32,
    full_h: u32,
    tiles: &[InkMaskTile<'_>],
    margin: u32,
    max_roi_pixels: usize,
) -> Result<Option<AutoInkRoi>, EngineError> {
    if full_w == 0 || full_h == 0 {
        return Err(EngineError::InvalidDimensions);
    }

    let mut min_x = u32::MAX;
    let mut min_y = u32::MAX;
    let mut max_x = 0u32;
    let mut max_y = 0u32;

    for tile in tiles {
        let tw = tile.w as usize;
        let th = tile.h as usize;
        let tn = tw.checked_mul(th).ok_or(EngineError::InvalidDimensions)?;
        if tile.bits.len() != tn {
            return Err(EngineError::BufferLengthMismatch);
        }
        if let Some(inter) = tile.interior {
            if inter.len() != tn {
                return Err(EngineError::BufferLengthMismatch);
            }
        }
        let tile_rect = RoiRect {
            x: tile.x,
            y: tile.y,
            w: tile.w,
            h: tile.h,
        };
        if !tile_rect.fits_within(full_w, full_h) {
            return Err(EngineError::RoiOutOfBounds);
        }

        for i in 0..tn {
            let inside_ok = match tile.interior {
                Some(int) => int[i] != 0,
                None => true,
            };
            if tile.bits[i] != 0 && inside_ok {
                let u = tile.x + (i % tw) as u32;
                let v = tile.y + (i / tw) as u32;
                min_x = min_x.min(u);
                min_y = min_y.min(v);
                max_x = max_x.max(u + 1);
                max_y = max_y.max(v + 1);
            }
        }
    }

    if max_x == 0 || min_x >= max_x || min_y >= max_y {
        return Ok(None);
    }

    let ink_bounds = RoiRect {
        x: min_x,
        y: min_y,
        w: max_x - min_x,
        h: max_y - min_y,
    };

    let rx = min_x.saturating_sub(margin);
    let ry = min_y.saturating_sub(margin);
    let r_right = max_x.saturating_add(margin).min(full_w);
    let r_bottom = max_y.saturating_add(margin).min(full_h);
    let rw = r_right - rx;
    let rh = r_bottom - ry;

    let roi = RoiRect {
        x: rx,
        y: ry,
        w: rw,
        h: rh,
    };
    let cap = max_roi_pixels.min(MAX_REPAIR_ROI_PIXELS);
    let roi_n = roi.pixel_count().ok_or(EngineError::InvalidDimensions)?;
    if roi_n > cap {
        return Err(EngineError::RoiTooLarge);
    }

    let mut mask_rgba = vec![0u8; roi_n * 4];
    let mut ink_pixels = 0usize;

    for tile in tiles {
        let tw = tile.w as usize;
        let tn = tw * (tile.h as usize);
        for i in 0..tn {
            let inside_ok = match tile.interior {
                Some(int) => int[i] != 0,
                None => true,
            };
            if tile.bits[i] == 0 || !inside_ok {
                continue;
            }
            let u = tile.x + (i % tw) as u32;
            let v = tile.y + (i / tw) as u32;
            let local_idx = ((v - ry) as usize) * (rw as usize) + ((u - rx) as usize);
            let k = local_idx * 4;
            if mask_rgba[k + 3] == 0 {
                // Warna penanda ungu-biru identik `autoInk` di `repair-ui.js` baris 99.
                mask_rgba[k] = 110;
                mask_rgba[k + 1] = 70;
                mask_rgba[k + 2] = 255;
                mask_rgba[k + 3] = 255;
                ink_pixels += 1;
            }
        }
    }

    Ok(Some(AutoInkRoi {
        ink_bounds,
        roi,
        mask_rgba,
        ink_pixels,
    }))
}

/// Helper untuk membangun [`AutoInkRoi`] langsung dari [`DetectedBubble`] hasil `cleaner::detect_bubble`.
pub fn auto_ink_from_detected_bubble(
    bubble: &DetectedBubble,
    full_w: u32,
    full_h: u32,
    margin: u32,
    max_roi_pixels: usize,
) -> Result<Option<AutoInkRoi>, EngineError> {
    let tile = InkMaskTile {
        x: bubble.roi.x,
        y: bubble.roi.y,
        w: bubble.roi.w,
        h: bubble.roi.h,
        bits: &bubble.ink_mask,
        interior: Some(&bubble.interior_mask),
    };
    build_auto_ink_roi(full_w, full_h, &[tile], margin, max_roi_pixels)
}

/// Port dari `smartBubble(b)` di `repair-ui.js` baris 107–113:
/// mengekstrak mask huruf otomatis dari [`DetectedBubble`] lalu menjalankan Smart Repair
/// pada latar balon tanpa menyentuh garis balon maupun piksel di luar mask huruf.
pub fn smart_repair_bubble_in_place(
    full_rgba: &mut [u8],
    full_w: u32,
    full_h: u32,
    bubble: &DetectedBubble,
    method: RepairMethod,
) -> Result<Option<RepairResult>, EngineError> {
    validate_rgba_buffer(full_rgba.len(), full_w, full_h, None)?;
    let Some(auto_ink) = auto_ink_from_detected_bubble(
        bubble,
        full_w,
        full_h,
        DEFAULT_REPAIR_MARGIN_PX,
        DEFAULT_HARVEST_MAX_PIXELS,
    )?
    else {
        return Ok(None);
    };

    let roi = auto_ink.roi;
    let fw = full_w as usize;
    let rw = roi.w as usize;
    let rh = roi.h as usize;
    let ox = roi.x as usize;
    let oy = roi.y as usize;

    let mut crop_rgba = vec![0u8; rw * rh * 4];
    for ry in 0..rh {
        let src = ((oy + ry) * fw + ox) * 4;
        let dst = (ry * rw) * 4;
        crop_rgba[dst..dst + rw * 4].copy_from_slice(&full_rgba[src..src + rw * 4]);
    }

    let opts = RepairOptions {
        mode: RepairTargetMode::All,
        method,
        threshold: 42.0,
        spread: 0,
        seal: 5,
        reference_canvas_width: Some(full_w),
        max_roi_pixels: DEFAULT_HARVEST_MAX_PIXELS,
    };

    let repaired = repair_roi_rgba_in_place(&mut crop_rgba, &auto_ink.mask_rgba, roi.w, roi.h, &opts)?;
    if repaired > 0 {
        for ry in 0..rh {
            let src = (ry * rw) * 4;
            let dst = ((oy + ry) * fw + ox) * 4;
            full_rgba[dst..dst + rw * 4].copy_from_slice(&crop_rgba[src..src + rw * 4]);
        }
    }

    Ok(Some(RepairResult {
        roi,
        repaired_pixels: repaired,
    }))
}
