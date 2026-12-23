//! Modul pembersihan balon standar & morfologi piksel (port dari `cleaner.js` baris 5–112).
//!
//! ## Kontrak Buffer & Keamanan Memori
//! - Seluruh input gambar menggunakan kontrak **`Straight RGBA8`** (`[R, G, B, A]`,
//!   `4 * width * height` byte, tanpa premultiplied alpha).
//! - Operasi ROI dibatasi oleh [`MAX_CLEANER_ROI_PIXELS`] (`4.000.000` piksel / ~4,0 MP)
//!   dan divalidasi dengan `checked_mul` agar tidak pernah memicu integer overflow atau OOM.
//! - Fungsi pembersihan mengembalikan offset ROI [`RoiRect`] dalam koordinat sumber penuh
//!   dan dijamin hanya mengubah piksel yang termasuk di dalam `ink_mask` (0 perubahan di luar mask).

use crate::colors::{chebyshev_distance, quantize_rgb444};
use crate::{validate_rgba_buffer, EngineError};

/// Batas aman maksimum ukuran area kerja ROI `cleaner` (~4,0 MP = `2000 x 2000` piksel).
pub const MAX_CLEANER_ROI_PIXELS: usize = 4_000_000;

/// Toleransi warna kertas default pada `cleaner.js` (`bubble(ctx, px, py, tolerance = 34)`).
pub const DEFAULT_BUBBLE_TOLERANCE: u8 = 34;

/// Kotak Region of Interest (ROI) dalam sistem koordinat piksel gambar sumber penuh.
#[derive(Debug, Clone, Copy, PartialEq, Eq)]
pub struct RoiRect {
    pub x: u32,
    pub y: u32,
    pub w: u32,
    pub h: u32,
}

impl RoiRect {
    #[inline]
    pub fn pixel_count(self) -> Option<usize> {
        (self.w as usize).checked_mul(self.h as usize)
    }

    #[inline]
    pub fn contains_point(self, px: i32, py: i32) -> bool {
        if px < 0 || py < 0 {
            return false;
        }
        let ux = px as u32;
        let uy = py as u32;
        ux >= self.x
            && uy >= self.y
            && ux < self.x.saturating_add(self.w)
            && uy < self.y.saturating_add(self.h)
    }

    #[inline]
    pub fn fits_within(self, full_w: u32, full_h: u32) -> bool {
        matches!(self.x.checked_add(self.w), Some(r) if r <= full_w)
            && matches!(self.y.checked_add(self.h), Some(b) if b <= full_h)
    }
}

/// Konfigurasi deteksi & pembersihan balon standar (`cleaner::detect_bubble`).
#[derive(Debug, Clone, Copy, PartialEq, Eq)]
pub struct BubbleCleanOptions {
    /// Toleransi jarak warna maksimum per kanal RGB (`0..=255`, default `34`).
    pub tolerance: u8,
    /// Radius penutup celah garis luar balon dalam piksel (default `0` = identik `cleaner.js`).
    /// Bila `> 0`, celah tipis hingga `2 * seal` piksel pada garis luar balon ditutup memakai
    /// erosi-dilasi morfologi sebelum flood-fill agar tidak bocor keluar.
    pub seal: u32,
}

impl Default for BubbleCleanOptions {
    fn default() -> Self {
        Self {
            tolerance: DEFAULT_BUBBLE_TOLERANCE,
            seal: 0,
        }
    }
}

/// Hasil deteksi satu balon tertutup dari `detect_bubble` (port objek return `Cleaner.bubble`).
#[derive(Debug, Clone, PartialEq)]
pub struct DetectedBubble {
    /// Koordinat X pusat optik balon dalam piksel gambar sumber penuh.
    pub center_x: f64,
    /// Koordinat Y pusat optik balon dalam piksel gambar sumber penuh.
    pub center_y: f64,
    /// Lebar bentang maksimum interior balon (`sw`).
    pub width: u32,
    /// Tinggi bentang maksimum interior balon (`sh`).
    pub height: u32,
    /// Warna kertas dominan `[R, G, B, A]` dari titik benih (`seed`).
    pub paper_rgba: [u8; 4],
    /// Jumlah piksel pulau tinta tertutup di dalam balon sebelum ekspansi tepi 3x3 (`holes.length`).
    pub hole_pixels: usize,
    /// Jumlah total piksel mask tinta sesudah ekspansi anti-aliasing 3x3 di dalam interior balon.
    pub mask_pixels: usize,
    /// Offset & ukuran kotak ROI ketat tempat interior balon berada pada gambar sumber penuh.
    pub roi: RoiRect,
    /// Mask interior balon berukuran `roi.w * roi.h` (`1` = dalam balon, `0` = luar balon).
    pub interior_mask: Vec<u8>,
    /// Mask tinta yang perlu dihapus berukuran `roi.w * roi.h` (`1` = tinta + fringe 3x3 di dalam balon).
    pub ink_mask: Vec<u8>,
}

impl DetectedBubble {
    /// Port dari `found.contains(u, v)` di `cleaner.js` baris 81.
    #[inline]
    pub fn contains(&self, u: f64, v: f64) -> bool {
        let rx = u.round() as i64 - self.roi.x as i64;
        let ry = v.round() as i64 - self.roi.y as i64;
        if rx < 0 || ry < 0 || rx >= self.roi.w as i64 || ry >= self.roi.h as i64 {
            return false;
        }
        let idx = (ry as usize) * (self.roi.w as usize) + (rx as usize);
        self.interior_mask[idx] != 0
    }

    /// Menerapkan pembersihan standar (mengecat piksel `ink_mask == 1` dengan `paper_rgba`)
    /// langsung ke buffer gambar sumber penuh `Straight RGBA8`.
    /// Piksel di luar `ink_mask` dijamin 100% tidak berubah (0 byte tertulis di luar mask).
    pub fn apply_to_full_rgba(
        &self,
        full_rgba: &mut [u8],
        full_w: u32,
        full_h: u32,
    ) -> Result<RoiRect, EngineError> {
        validate_rgba_buffer(full_rgba.len(), full_w, full_h, None)?;
        if !self.roi.fits_within(full_w, full_h) {
            return Err(EngineError::RoiOutOfBounds);
        }

        let fw = full_w as usize;
        let rw = self.roi.w as usize;
        let rh = self.roi.h as usize;
        let ox = self.roi.x as usize;
        let oy = self.roi.y as usize;

        for ry in 0..rh {
            let mask_row = ry * rw;
            let img_row = (oy + ry) * fw + ox;
            for rx in 0..rw {
                if self.ink_mask[mask_row + rx] != 0 {
                    let dst = (img_row + rx) * 4;
                    full_rgba[dst..dst + 4].copy_from_slice(&self.paper_rgba);
                }
            }
        }
        Ok(self.roi)
    }

    /// Mengekstrak patch ROI `Straight RGBA8` (`roi.w * roi.h * 4` byte) yang sudah dibersihkan
    /// beserta offset `self.roi`, tanpa memodifikasi buffer sumber penuh.
    pub fn extract_cleaned_roi_patch(
        &self,
        full_rgba: &[u8],
        full_w: u32,
        full_h: u32,
    ) -> Result<(RoiRect, Vec<u8>), EngineError> {
        validate_rgba_buffer(full_rgba.len(), full_w, full_h, None)?;
        if !self.roi.fits_within(full_w, full_h) {
            return Err(EngineError::RoiOutOfBounds);
        }

        let fw = full_w as usize;
        let rw = self.roi.w as usize;
        let rh = self.roi.h as usize;
        let ox = self.roi.x as usize;
        let oy = self.roi.y as usize;
        let mut patch = vec![0u8; rw * rh * 4];

        for ry in 0..rh {
            let src_start = ((oy + ry) * fw + ox) * 4;
            let dst_start = (ry * rw) * 4;
            let row_bytes = rw * 4;
            patch[dst_start..dst_start + row_bytes]
                .copy_from_slice(&full_rgba[src_start..src_start + row_bytes]);

            let mask_row = ry * rw;
            for rx in 0..rw {
                if self.ink_mask[mask_row + rx] != 0 {
                    let p = dst_start + rx * 4;
                    patch[p..p + 4].copy_from_slice(&self.paper_rgba);
                }
            }
        }
        Ok((self.roi, patch))
    }
}

/// Morfologi dilasi (`is_max = true`) atau erosi (`is_max = false`) kotak terpisah (separable
/// sliding-window monotonic deque) dengan kompleksitas waktu `O(w * h)` independen dari `radius`.
///
/// Port generik presisi dari `extrema(src, w, h, r, max)` di `cleaner.js` baris 95–112.
fn extrema_generic<T: Copy + PartialOrd>(
    src: &[T],
    w: usize,
    h: usize,
    radius: usize,
    is_max: bool,
    zero: T,
) -> Vec<T> {
    let n = w * h;
    debug_assert_eq!(src.len(), n);
    if n == 0 || radius == 0 {
        return src.to_vec();
    }

    let mut tmp = vec![zero; n];
    let mut out = vec![zero; n];
    let mut deque = vec![0usize; w.max(h)];

    #[allow(clippy::too_many_arguments)]
    fn pass<T: Copy + PartialOrd>(
        from: &[T],
        to: &mut [T],
        a: usize,
        b: usize,
        step: usize,
        stride: usize,
        r: usize,
        is_max: bool,
        q: &mut [usize],
    ) {
        for j in 0..b {
            let s = j * stride;
            let mut head = 0usize;
            let mut tail = 0usize;
            let mut t = 0usize;
            for i in 0..a {
                let limit = a.min(i + r + 1);
                while t < limit {
                    let val = from[s + t * step];
                    while tail > head {
                        let back = from[s + q[tail - 1] * step];
                        let pop = if is_max { back <= val } else { back >= val };
                        if pop {
                            tail -= 1;
                        } else {
                            break;
                        }
                    }
                    q[tail] = t;
                    tail += 1;
                    t += 1;
                }
                while i > r && q[head] < i - r {
                    head += 1;
                }
                to[s + i * step] = from[s + q[head] * step];
            }
        }
    }

    pass(src, &mut tmp, w, h, 1, w, radius, is_max, &mut deque);
    pass(&tmp, &mut out, h, w, w, 1, radius, is_max, &mut deque);
    out
}

/// Morfologi sliding-window `O(w * h)` pada buffer `f32` (dipakai untuk penutupan kontras `light`).
pub fn extrema_f32(src: &[f32], w: usize, h: usize, radius: usize, is_max: bool) -> Vec<f32> {
    extrema_generic(src, w, h, radius, is_max, 0.0)
}

/// Morfologi sliding-window `O(w * h)` pada buffer `u8` (dipakai untuk dilasi/erosi mask biner).
pub fn extrema_u8(src: &[u8], w: usize, h: usize, radius: usize, is_max: bool) -> Vec<u8> {
    extrema_generic(src, w, h, radius, is_max, 0)
}

#[derive(Clone, Copy)]
struct ColorBin {
    score: f64,
    dist_sq: f64,
    far_sq: f64,
    closest_p: usize,
    outer_p: usize,
}

/// Mendeteksi balon tertutup di sekitar koordinat ketukan `(px, py)` pada potongan ROI `Straight RGBA8`
/// dengan offset `(roi_offset_x, roi_offset_y)` terhadap gambar sumber berukuran `(full_w, full_h)`.
///
/// Mengembalikan:
/// - `Ok(Some(DetectedBubble))` jika balon tertutup yang valid ditemukan,
/// - `Ok(None)` jika area terbuka/bocor atau bukan balon yang valid,
/// - `Err(EngineError)` jika dimensi/buffer tidak valid atau melampaui [`MAX_CLEANER_ROI_PIXELS`].
#[allow(clippy::too_many_arguments, clippy::needless_range_loop)]
pub fn detect_bubble_in_roi(
    roi_rgba: &[u8],
    roi_w: u32,
    roi_h: u32,
    roi_offset_x: u32,
    roi_offset_y: u32,
    full_w: u32,
    full_h: u32,
    px: f64,
    py: f64,
    options: BubbleCleanOptions,
) -> Result<Option<DetectedBubble>, EngineError> {
    let n = validate_rgba_buffer(roi_rgba.len(), roi_w, roi_h, Some(MAX_CLEANER_ROI_PIXELS))?;
    let input_roi = RoiRect {
        x: roi_offset_x,
        y: roi_offset_y,
        w: roi_w,
        h: roi_h,
    };
    if full_w == 0 || full_h == 0 || !input_roi.fits_within(full_w, full_h) {
        return Err(EngineError::RoiOutOfBounds);
    }

    let w = roi_w as usize;
    let h = roi_h as usize;
    if w < 23 || h < 20 {
        return Ok(None);
    }

    let a = (px - roi_offset_x as f64).round() as isize;
    let b = (py - roi_offset_y as f64).round() as isize;
    if a < 0 || b < 0 || (a as usize) >= w || (b as usize) >= h {
        return Ok(None);
    }

    let radius = ((full_w as usize) / 47).clamp(10, 36) as isize;
    let rad_sq = (radius * radius) as f64;

    // Bin warna 12-bit (0..4096) dengan urutan kemunculan pertama yang deterministik (setara JS Map).
    let mut bin_lookup = vec![u16::MAX; 4096];
    let mut bins: Vec<ColorBin> = Vec::with_capacity(32);

    let j_start = (b - radius).max(0) as usize;
    let j_end = (b + radius).min((h - 1) as isize) as usize;
    let i_start = (a - radius).max(0) as usize;
    let i_end = (a + radius).min((w - 1) as isize) as usize;

    for j in j_start..=j_end {
        for i in i_start..=i_end {
            let p = j * w + i;
            let k = p * 4;
            if roi_rgba[k + 3] < 155 {
                continue;
            }
            let key = quantize_rgb444(roi_rgba[k], roi_rgba[k + 1], roi_rgba[k + 2]);
            let dx = (i as isize - a) as f64;
            let dy = (j as isize - b) as f64;
            let dist = dx * dx + dy * dy;
            let weight = 1.0 / (1.0 + dist / rad_sq);

            let slot = bin_lookup[key];
            if slot == u16::MAX {
                bin_lookup[key] = bins.len() as u16;
                bins.push(ColorBin {
                    score: weight,
                    dist_sq: dist,
                    far_sq: dist,
                    closest_p: p,
                    outer_p: p,
                });
            } else {
                let entry = &mut bins[slot as usize];
                entry.score += weight;
                if dist < entry.dist_sq {
                    entry.dist_sq = dist;
                    entry.closest_p = p;
                }
                if dist > entry.far_sq {
                    entry.far_sq = dist;
                    entry.outer_p = p;
                }
            }
        }
    }

    // Sort stabil menurun berdasarkan skor (setara `[...bins.values()].sort((a,b)=>b.score-a.score)`).
    bins.sort_by(|x, y| y.score.total_cmp(&x.score));

    // Kumpulkan hingga 2 titik kandidat (terdekat & terjauh) dari 4 bin teratas
    // agar pulau putih kecil di tengah huruf 'O' tidak menjebak deteksi.
    let mut seeds = Vec::with_capacity(8);
    for bin in bins.iter().take(4) {
        seeds.push(bin.closest_p);
        if bin.outer_p != bin.closest_p {
            seeds.push(bin.outer_p);
        }
    }

    let mut state = vec![0u8; n];
    let mut queue = vec![0usize; n];
    let tol = options.tolerance;
    let seal_r = options.seal as usize;

    for seed in seeds {
        let sk = seed * 4;
        let seed_rgb = [roi_rgba[sk], roi_rgba[sk + 1], roi_rgba[sk + 2]];
        let seed_rgba = [roi_rgba[sk], roi_rgba[sk + 1], roi_rgba[sk + 2], roi_rgba[sk + 3]];

        state.fill(0);
        let mut left = w;
        let mut right = 0usize;
        let mut top = h;
        let mut bottom = 0usize;
        let mut leak = false;

        let fill: usize = if seal_r == 0 {
            // Jalur standar identik 100% dengan `cleaner.js` baris 30–45.
            let mut head = 0usize;
            let mut tail = 0usize;

            let visit = |p: usize, state: &mut [u8], queue: &mut [usize], tail: &mut usize| {
                if state[p] != 0 {
                    return;
                }
                let off = p * 4;
                state[p] = 2;
                if roi_rgba[off + 3] > 150
                    && chebyshev_distance(
                        [roi_rgba[off], roi_rgba[off + 1], roi_rgba[off + 2]],
                        seed_rgb,
                    ) <= tol
                {
                    state[p] = 1;
                    queue[*tail] = p;
                    *tail += 1;
                }
            };

            visit(seed, &mut state, &mut queue, &mut tail);
            while head < tail {
                let p = queue[head];
                head += 1;
                let i = p % w;
                let j = p / w;
                if i < 1 || j < 1 || i >= w - 1 || j >= h - 1 {
                    leak = true;
                    break;
                }
                left = left.min(i);
                right = right.max(i);
                top = top.min(j);
                bottom = bottom.max(j);
                visit(p - 1, &mut state, &mut queue, &mut tail);
                visit(p + 1, &mut state, &mut queue, &mut tail);
                visit(p - w, &mut state, &mut queue, &mut tail);
                visit(p + w, &mut state, &mut queue, &mut tail);
            }
            tail
        } else {
            // Jalur `seal > 0`: opening geodesik untuk menutup celah garis balon <= 2 * seal_r px.
            let mut passable = vec![0u8; n];
            for p in 0..n {
                let off = p * 4;
                if roi_rgba[off + 3] > 150
                    && chebyshev_distance(
                        [roi_rgba[off], roi_rgba[off + 1], roi_rgba[off + 2]],
                        seed_rgb,
                    ) <= tol
                {
                    passable[p] = 1;
                }
            }
            let eroded = extrema_u8(&passable, w, h, seal_r, false);

            // Cari titik awal eroded di `seed` atau tetangga dalam radius `seal_r`.
            let sx = seed % w;
            let sy = seed / w;
            let mut start_p = None;
            if eroded[seed] != 0 {
                start_p = Some(seed);
            } else {
                'search: for dy in -(seal_r as isize)..=(seal_r as isize) {
                    for dx in -(seal_r as isize)..=(seal_r as isize) {
                        let nx = sx as isize + dx;
                        let ny = sy as isize + dy;
                        if nx >= 1 && ny >= 1 && (nx as usize) < w - 1 && (ny as usize) < h - 1 {
                            let cand = (ny as usize) * w + (nx as usize);
                            if eroded[cand] != 0 {
                                start_p = Some(cand);
                                break 'search;
                            }
                        }
                    }
                }
            }

            let Some(eroded_seed) = start_p else {
                continue;
            };

            let mut core = vec![0u8; n];
            let mut head = 0usize;
            let mut tail = 0usize;
            core[eroded_seed] = 1;
            queue[tail] = eroded_seed;
            tail += 1;

            while head < tail {
                let p = queue[head];
                head += 1;
                let i = p % w;
                let j = p / w;
                if i <= seal_r || j <= seal_r || i + seal_r >= w - 1 || j + seal_r >= h - 1 {
                    leak = true;
                    break;
                }
                for nb in [p - 1, p + 1, p - w, p + w] {
                    if core[nb] == 0 && eroded[nb] != 0 {
                        core[nb] = 1;
                        queue[tail] = nb;
                        tail += 1;
                    }
                }
            }

            if leak {
                continue;
            }

            let dilated = extrema_u8(&core, w, h, seal_r, true);
            let mut count_fill = 0usize;
            for p in 0..n {
                if dilated[p] != 0 && passable[p] != 0 {
                    let i = p % w;
                    let j = p / w;
                    if i < 1 || j < 1 || i >= w - 1 || j >= h - 1 {
                        leak = true;
                        break;
                    }
                    state[p] = 1;
                    left = left.min(i);
                    right = right.max(i);
                    top = top.min(j);
                    bottom = bottom.max(j);
                    count_fill += 1;
                }
            }
            count_fill
        };

        if leak
            || right <= left
            || bottom <= top
            || right - left < 21
            || bottom - top < 18
            || fill < 350
            || (fill as f64) < 0.23 * ((right - left) * (bottom - top)) as f64
            || fill > 2_500_000
        {
            continue;
        }

        // Flood-fill kedua dari bingkai luar `[left-1 ..= right+1] x [top-1 ..= bottom+1]`
        // untuk memisahkan latar luar balon (`state == 3`) dari pulau tinta tertutup di dalam balon.
        let mut head = 0usize;
        let mut tail = 0usize;
        let mark_exterior = |p: usize, state: &mut [u8], queue: &mut [usize], tail: &mut usize| {
            if state[p] != 1 && state[p] != 3 {
                state[p] = 3;
                queue[*tail] = p;
                *tail += 1;
            }
        };

        for i in (left - 1)..=(right + 1) {
            mark_exterior((top - 1) * w + i, &mut state, &mut queue, &mut tail);
            mark_exterior((bottom + 1) * w + i, &mut state, &mut queue, &mut tail);
        }
        for j in top..=bottom {
            mark_exterior(j * w + (left - 1), &mut state, &mut queue, &mut tail);
            mark_exterior(j * w + (right + 1), &mut state, &mut queue, &mut tail);
        }

        while head < tail {
            let p = queue[head];
            head += 1;
            let i = p % w;
            let j = p / w;
            if i > left - 1 {
                mark_exterior(p - 1, &mut state, &mut queue, &mut tail);
            }
            if i < right + 1 {
                mark_exterior(p + 1, &mut state, &mut queue, &mut tail);
            }
            if j > top - 1 {
                mark_exterior(p - w, &mut state, &mut queue, &mut tail);
            }
            if j < bottom + 1 {
                mark_exterior(p + w, &mut state, &mut queue, &mut tail);
            }
        }

        let tap_idx = (b as usize) * w + (a as usize);
        if state[tap_idx] == 3 {
            continue;
        }

        let mut cx = 0.0_f64;
        let mut cy = 0.0_f64;
        let mut count = 0usize;
        let mut sw = 0usize;
        let mut sh = 0usize;
        let mut holes = Vec::new();
        let mut rows = vec![0usize; h];
        let mut cols = vec![0usize; w];

        for j in top..=bottom {
            for i in left..=right {
                let p = j * w + i;
                if state[p] == 3 {
                    continue;
                }
                cx += i as f64;
                cy += j as f64;
                count += 1;
                rows[j] += 1;
                sw = sw.max(rows[j]);
                cols[i] += 1;
                sh = sh.max(cols[i]);
                if state[p] != 1 {
                    holes.push(p);
                }
            }
        }

        let full_area = (full_w as f64) * (full_h as f64);
        if (fill as f64) < (count as f64) * 0.42
            || (count as f64) < 0.34 * ((right - left) * (bottom - top)) as f64
            || (count as f64) > full_area * 0.85
        {
            continue;
        }

        cx /= count as f64;
        cy /= count as f64;

        // Pangkas pengaruh ekor balon panjang memakai baris & kolom tengah (>= 68% lebar/tinggi maks).
        let mut tx = 0.0_f64;
        let mut ty = 0.0_f64;
        let mut nx = 0usize;
        let mut ny = 0usize;
        for j in top..=bottom {
            if (rows[j] as f64) >= (sw as f64) * 0.68 {
                ty += j as f64;
                ny += 1;
            }
        }
        for i in left..=right {
            if (cols[i] as f64) >= (sh as f64) * 0.68 {
                tx += i as f64;
                nx += 1;
            }
        }
        if (nx as f64) > (sw as f64) * 0.33 && (ny as f64) > (sh as f64) * 0.33 {
            cx = tx / (nx as f64);
            cy = ty / (ny as f64);
        }

        if (cx - a as f64).abs() > (sw as f64) * 0.63 || (cy - b as f64).abs() > (sh as f64) * 0.63
        {
            continue;
        }

        // Bangun ROI ketat `[left..=right] x [top..=bottom]` beserta `interior_mask` dan `ink_mask`.
        // Catatan: seluruh bingkai `left-1`, `right+1`, `top-1`, `bottom+1` bernilai `state == 3`,
        // sehingga tetangga 3x3 yang memenuhi `state[q] != 3` selalu berada di dalam `[left..=right] x [top..=bottom]`.
        let tight_w = right - left + 1;
        let tight_h = bottom - top + 1;
        let tight_n = tight_w * tight_h;
        let mut interior_mask = vec![0u8; tight_n];
        let mut ink_mask = vec![0u8; tight_n];

        for j in top..=bottom {
            let dst_row = (j - top) * tight_w;
            let src_row = j * w;
            for i in left..=right {
                if state[src_row + i] != 3 {
                    interior_mask[dst_row + (i - left)] = 1;
                }
            }
        }

        let mut mask_pixels = 0usize;
        for &p in &holes {
            let neighbors = [
                p,
                p - 1,
                p + 1,
                p - w,
                p + w,
                p - w - 1,
                p - w + 1,
                p + w - 1,
                p + w + 1,
            ];
            for q in neighbors {
                if state[q] == 3 {
                    continue;
                }
                let qx = (q % w) - left;
                let qy = (q / w) - top;
                let slot = &mut ink_mask[qy * tight_w + qx];
                if *slot == 0 {
                    *slot = 1;
                    mask_pixels += 1;
                }
            }
        }

        let tight_roi = RoiRect {
            x: roi_offset_x + left as u32,
            y: roi_offset_y + top as u32,
            w: tight_w as u32,
            h: tight_h as u32,
        };

        return Ok(Some(DetectedBubble {
            center_x: cx + roi_offset_x as f64,
            center_y: cy + roi_offset_y as f64,
            width: sw as u32,
            height: sh as u32,
            paper_rgba: seed_rgba,
            hole_pixels: holes.len(),
            mask_pixels,
            roi: tight_roi,
            interior_mask,
            ink_mask,
        }));
    }

    Ok(None)
}

/// Mendeteksi balon tertutup di sekitar koordinat `(px, py)` pada gambar sumber penuh `Straight RGBA8`.
///
/// Secara otomatis memotong jendela kerja lokal di sekitar `(px, py)` (maksimal `2000 x 2000` piksel
/// = `4.000.000` piksel <= [`MAX_CLEANER_ROI_PIXELS`]) selaras dengan `Cleaner.bubble` di `cleaner.js`.
pub fn detect_bubble(
    full_rgba: &[u8],
    full_w: u32,
    full_h: u32,
    px: f64,
    py: f64,
    options: BubbleCleanOptions,
) -> Result<Option<DetectedBubble>, EngineError> {
    validate_rgba_buffer(full_rgba.len(), full_w, full_h, None)?;

    // Radius jendela lokal `480..=1000` px sehingga ukuran jendela `2*r x 2*r` selalu <= 4,0 MP.
    let r = ((full_w as f64) * 0.76).round().clamp(480.0, 1000.0) as i64;
    let win_x = ((px - r as f64).floor() as i64).max(0) as u32;
    let win_y = ((py - r as f64).floor() as i64).max(0) as u32;
    if win_x >= full_w || win_y >= full_h {
        return Ok(None);
    }
    let win_w = (full_w - win_x).min((2 * r) as u32);
    let win_h = (full_h - win_y).min((2 * r) as u32);

    if win_x == 0 && win_y == 0 && win_w == full_w && win_h == full_h {
        return detect_bubble_in_roi(full_rgba, full_w, full_h, 0, 0, full_w, full_h, px, py, options);
    }

    let fw = full_w as usize;
    let ww = win_w as usize;
    let wh = win_h as usize;
    let mut crop = vec![0u8; ww * wh * 4];
    for row in 0..wh {
        let src = (((win_y as usize) + row) * fw + (win_x as usize)) * 4;
        let dst = row * ww * 4;
        crop[dst..dst + ww * 4].copy_from_slice(&full_rgba[src..src + ww * 4]);
    }

    detect_bubble_in_roi(
        &crop, win_w, win_h, win_x, win_y, full_w, full_h, px, py, options,
    )
}

/// Mendeteksi sekaligus membersihkan balon tertutup secara langsung (*in-place*) pada buffer
/// `Straight RGBA8`, dan mengembalikan [`DetectedBubble`] (yang memuat `roi` offset perubahan).
pub fn clean_bubble_in_place(
    full_rgba: &mut [u8],
    full_w: u32,
    full_h: u32,
    px: f64,
    py: f64,
    options: BubbleCleanOptions,
) -> Result<Option<DetectedBubble>, EngineError> {
    let maybe_bubble = detect_bubble(full_rgba, full_w, full_h, px, py, options)?;
    if let Some(ref b) = maybe_bubble {
        b.apply_to_full_rgba(full_rgba, full_w, full_h)?;
    }
    Ok(maybe_bubble)
}
