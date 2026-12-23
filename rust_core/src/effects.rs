//! Proyeksi teks ke segi empat konveks + 7 deformasi lengkung (port `Warp` di `effects.js`).
//!
//! ## Kontrak Format Piksel: `Premultiplied RGBA8`
//! Berbeda dengan `cleaner`/`repair`/`bubbles` (yang `Straight RGBA8`), modul ini
//! **membaca dan menulis buffer `Premultiplied RGBA8`** (`[R, G, B, A]`, `R,G,B <= A`),
//! persis format `Bitmap.Config.ARGB_8888` Android (`copyPixelsToBuffer`). Interpolasi bilinear
//! dilakukan langsung pada nilai premultiplied sehingga tepi stroke/gradasi semi-transparan tidak
//! menggelap (tidak ada halo hitam). Hasil matematisnya identik dengan JS (yang membobot kanal
//! straight dengan alpha), hanya tanpa konversi bolak-balik.
//!
//! ## Alur dua tahap
//! 1. [`plan`] menghitung ukuran bitmap sumber `(src_w, src_h)` yang harus dirender Kotlin.
//!    Kotlin menggambar teks pada kanvas tersebut dengan `translate(src_w/2, src_h/2)` dan
//!    `scale(src_w/box_w, src_h/box_h)` (tanpa warp/rotasi/bayangan).
//! 2. [`warp_premultiplied`] memetakan balik (backward mapping) ke bitmap keluaran.

use crate::EngineError;

pub type Point = [f64; 2];
pub type Quad = [Point; 4];

/// Batas piksel bitmap sumber (`2.4 MP` di JS) dan keluaran (`2.5 MP`).
pub const SOURCE_PIXEL_BUDGET: f64 = 2_400_000.0;
pub const OUTPUT_PIXEL_BUDGET: f64 = 2_500_000.0;
pub const MAX_SIDE: f64 = 8000.0;

/// Tujuh jenis deformasi lengkung (`Warp.column`) ditambah `None`.
#[derive(Debug, Clone, Copy, PartialEq, Eq)]
pub enum WarpKind {
    None,
    Arc,
    Wave,
    Bulge,
    Flag,
    Rise,
    Fan,
    Pinch,
}

impl WarpKind {
    pub fn from_js_name(name: &str) -> Self {
        match name {
            "arc" => Self::Arc,
            "wave" => Self::Wave,
            "bulge" => Self::Bulge,
            "flag" => Self::Flag,
            "rise" => Self::Rise,
            "fan" => Self::Fan,
            "pinch" => Self::Pinch,
            _ => Self::None,
        }
    }

    /// Kode integer stabil untuk JNI (`0 = none`, `1 = arc`, ... `7 = pinch`).
    pub fn from_code(code: i32) -> Option<Self> {
        Some(match code {
            0 => Self::None,
            1 => Self::Arc,
            2 => Self::Wave,
            3 => Self::Bulge,
            4 => Self::Flag,
            5 => Self::Rise,
            6 => Self::Fan,
            7 => Self::Pinch,
            _ => return None,
        })
    }

    fn weight(self) -> f64 {
        match self {
            Self::None => 0.0,
            Self::Arc => 0.78,
            Self::Wave => 0.76,
            Self::Bulge => 0.7,
            Self::Flag => 0.72,
            Self::Rise => 0.85,
            Self::Fan => 0.68,
            Self::Pinch => 0.64,
        }
    }
}

/// Persegi satuan relatif `[-0.5, 0.5]` (`Warp.square`).
pub const fn square() -> Quad {
    [[-0.5, -0.5], [0.5, -0.5], [0.5, 0.5], [-0.5, 0.5]]
}

/// `Warp.valid(q)`: 4 titik hingga, `|koordinat| <= 3`, konveks (cross product `> 0.04`).
pub fn valid(q: &Quad) -> bool {
    if !q.iter().all(|p| p.iter().all(|n| n.is_finite() && n.abs() <= 3.0)) {
        return false;
    }
    (0..4).all(|i| {
        let [x, y] = q[i];
        let [a, b] = q[(i + 1) % 4];
        let [c, d] = q[(i + 2) % 4];
        (a - x) * (d - y) - (b - y) * (c - x) > 0.04
    })
}

/// `Warp.map(q)`: homografi satuan -> quad (9 koefisien).
pub fn map(q: &Quad) -> [f64; 9] {
    let [[x0, y0], [x1, y1], [x2, y2], [x3, y3]] = *q;
    let dx = x0 - x1 + x2 - x3;
    let dy = y0 - y1 + y2 - y3;
    let u = x1 - x2;
    let v = y1 - y2;
    let p = x3 - x2;
    let t = y3 - y2;
    let g = (dx * t - dy * p) / (u * t - v * p);
    let h = (u * dy - v * dx) / (u * t - v * p);
    [x1 - x0 + g * x1, x3 - x0 + h * x3, x0, y1 - y0 + g * y1, y3 - y0 + h * y3, y0, g, h, 1.0]
}

/// `Warp.inverse([a..k])`: matriks adjugat 3x3.
pub fn inverse(m: &[f64; 9]) -> [f64; 9] {
    let [a, b, c, d, e, f, g, h, k] = *m;
    [
        e * k - f * h,
        c * h - b * k,
        b * f - c * e,
        f * g - d * k,
        a * k - c * g,
        c * d - a * f,
        d * h - e * g,
        b * g - a * h,
        a * e - b * d,
    ]
}

/// Deformasi kolom lokal `[geser, regang]` (`Warp.column`).
pub fn column(kind: WarpKind, t: f64, a: f64) -> [f64; 2] {
    let x = t.clamp(-1.0, 1.0);
    let q = x * x;
    let pi = std::f64::consts::PI;
    match kind {
        WarpKind::Arc => [a * 0.38 * (2.0 * q - 1.0), 1.0],
        WarpKind::Wave => [a * 0.37 * (pi * x).sin(), 1.0],
        WarpKind::Bulge => [0.0, 1.0 + a * 0.68 * (1.0 - q)],
        WarpKind::Flag => [
            a * 0.35 * (pi * (x + 0.24)).cos(),
            1.0 + a * 0.15 * (pi * (x + 0.24)).sin(),
        ],
        WarpKind::Rise => [-a * 0.42 * x, 1.0],
        WarpKind::Fan => [0.0, 1.0 + a * 0.66 * x],
        WarpKind::Pinch => [0.0, 1.0 - a * 0.62 * (1.0 - q)],
        WarpKind::None => [0.0, 1.0],
    }
}

/// `Warp.factor(l)`.
pub fn factor(kind: WarpKind, bend: f64) -> f64 {
    1.0 + (bend / 100.0).abs() * kind.weight()
}

/// `Warp.inside(q, x, y)`.
pub fn inside(q: &Quad, x: f64, y: f64) -> bool {
    (0..4).all(|i| {
        let [u, v] = q[i];
        let [a, b] = q[(i + 1) % 4];
        (a - u) * (y - v) - (b - v) * (x - u) >= 0.0
    })
}

/// Parameter tata letak label (subset `l` yang dipakai `Warp.box/corners/build`).
#[derive(Debug, Clone, Copy, PartialEq)]
pub struct WarpLayout {
    /// `l.w` — lebar kotak teks.
    pub width: f64,
    /// `h` — tinggi konten teks hasil layout.
    pub content_height: f64,
    /// `l.size` — ukuran font.
    pub size: f64,
    /// `l.stroke ? l.strokeSize : 0`.
    pub stroke_size: f64,
    pub kind: WarpKind,
    /// `l.bend` dalam `[-100, 100]`.
    pub bend: f64,
    pub quad: Option<Quad>,
}

/// `Warp.box(l, h)` -> `[W, total]`.
pub fn box_size(l: &WarpLayout) -> [f64; 2] {
    let pad = 3.0 + l.stroke_size + l.size * 0.12;
    [
        l.width + pad * 2.0,
        (l.content_height + pad * 2.0) * factor(l.kind, l.bend),
    ]
}

/// `Warp.corners(l, h)`.
pub fn corners(l: &WarpLayout) -> Quad {
    let [w, h] = box_size(l);
    let q = l.quad.unwrap_or_else(square);
    [
        [q[0][0] * w, q[0][1] * h],
        [q[1][0] * w, q[1][1] * h],
        [q[2][0] * w, q[2][1] * h],
        [q[3][0] * w, q[3][1] * h],
    ]
}

/// Rencana ukuran untuk satu panggilan Warp.
#[derive(Debug, Clone, Copy, PartialEq)]
pub struct WarpPlan {
    /// Kotak teks tanpa deformasi (`W`) dan tingginya (`H = total / factor`).
    pub box_w: f64,
    pub box_h: f64,
    pub factor: f64,
    /// Ukuran bitmap sumber yang harus dirender Kotlin (`Premultiplied RGBA8`).
    pub src_w: u32,
    pub src_h: u32,
    pub left: i64,
    pub top: i64,
    /// Kotak gambar di ruang layer (piksel, bilangan bulat).
    pub width: u32,
    pub height: u32,
    /// Ukuran bitmap keluaran.
    pub out_w: u32,
    pub out_h: u32,
    pub quad: Quad,
}

fn finite_positive(v: f64) -> bool {
    v.is_finite() && v > 0.0 && v < 100_000.0
}

/// Tahap 1: validasi parameter dan hitung ukuran bitmap (`checked_mul`, batas ~2.5 MP).
pub fn plan(l: &WarpLayout) -> Result<WarpPlan, EngineError> {
    if !finite_positive(l.width)
        || !finite_positive(l.content_height)
        || !l.size.is_finite()
        || l.size < 0.0
        || l.size > 10_000.0
        || !l.stroke_size.is_finite()
        || l.stroke_size < 0.0
        || l.stroke_size > 10_000.0
        || !l.bend.is_finite()
        || l.bend.abs() > 100.0
    {
        return Err(EngineError::InvalidParameter);
    }
    if let Some(q) = &l.quad {
        if !valid(q) {
            return Err(EngineError::InvalidParameter);
        }
    }
    let [bw, total] = box_size(l);
    let fctr = factor(l.kind, l.bend);
    let bh = total / fctr;
    let q = corners(l);
    let xs = q.iter().map(|p| p[0]);
    let ys = q.iter().map(|p| p[1]);
    let min_x = xs.clone().fold(f64::INFINITY, f64::min);
    let max_x = xs.fold(f64::NEG_INFINITY, f64::max);
    let min_y = ys.clone().fold(f64::INFINITY, f64::min);
    let max_y = ys.fold(f64::NEG_INFINITY, f64::max);
    let left = min_x.floor();
    let top = min_y.floor();
    let width = ((max_x.ceil() - left).max(1.0)) as u32;
    let height = ((max_y.ceil() - top).max(1.0)) as u32;
    let scale = 2.5_f64
        .min((SOURCE_PIXEL_BUDGET / (bw * bh)).sqrt())
        .min(MAX_SIDE / bw)
        .min(MAX_SIDE / bh);
    let src_w = ((bw * scale).ceil() as u32).max(2);
    let src_h = ((bh * scale).ceil() as u32).max(2);
    let s = 1.5_f64
        .min((OUTPUT_PIXEL_BUDGET / (width as f64 * height as f64)).sqrt())
        .min(MAX_SIDE / width as f64)
        .min(MAX_SIDE / height as f64);
    let out_w = (width as f64 * s).ceil() as u32;
    let out_h = (height as f64 * s).ceil() as u32;
    if out_w == 0 || out_h == 0 {
        return Err(EngineError::InvalidDimensions);
    }
    // Pastikan tidak overflow dan tetap di bawah batas aman.
    let src_px = (src_w as usize)
        .checked_mul(src_h as usize)
        .ok_or(EngineError::InvalidDimensions)?;
    let out_px = (out_w as usize)
        .checked_mul(out_h as usize)
        .ok_or(EngineError::InvalidDimensions)?;
    src_px.checked_mul(4).ok_or(EngineError::InvalidDimensions)?;
    out_px.checked_mul(4).ok_or(EngineError::InvalidDimensions)?;
    if src_px > 8_000_000 || out_px > 8_000_000 {
        return Err(EngineError::RoiTooLarge);
    }
    Ok(WarpPlan {
        box_w: bw,
        box_h: bh,
        factor: fctr,
        src_w,
        src_h,
        left: left as i64,
        top: top as i64,
        width,
        height,
        out_w,
        out_h,
        quad: q,
    })
}

/// Hasil Warp: bitmap `Premultiplied RGBA8` dan posisi gambarnya di ruang layer.
#[derive(Debug, Clone, PartialEq)]
pub struct WarpOutput {
    pub pixels: Vec<u8>,
    pub out_w: u32,
    pub out_h: u32,
    pub left: f64,
    pub top: f64,
    pub width: f64,
    pub height: f64,
}

#[inline]
fn to_u8(v: f64) -> u8 {
    crate::colors::f64_to_u8_clamped(v)
}

/// Tahap 2: backward mapping + bilinear premultiplied dari `src` (`plan.src_w * plan.src_h * 4`).
#[allow(clippy::chunks_exact_to_as_chunks)]
pub fn warp_premultiplied(
    src: &[u8],
    l: &WarpLayout,
    plan: &WarpPlan,
) -> Result<WarpOutput, EngineError> {
    crate::validate_rgba_buffer(src.len(), plan.src_w, plan.src_h, Some(8_000_000))?;
    let sw = plan.src_w as usize;
    let sh = plan.src_h as usize;
    let w = plan.out_w as usize;
    let hh = plan.out_h as usize;
    let fctr = plan.factor;
    let warped = fctr != 1.0;
    let m = inverse(&map(&plan.quad));
    let (a, b, f, d, e, k, g, mm, j) = (m[0], m[1], m[2], m[3], m[4], m[5], m[6], m[7], m[8]);
    let columns = sw.clamp(512, 8192);
    let mut profiles = vec![0.0_f32; (columns + 1) * 2];
    if warped {
        let (mut x_min, mut x_max) = (sw, 0usize);
        for (p, px) in src.chunks_exact(4).enumerate() {
            if px[3] > 8 {
                let x = p % sw;
                x_min = x_min.min(x);
                x_max = x_max.max(x);
            }
        }
        let span = ((x_max as f64) - (x_min as f64) + 1.0).max(1.0);
        for i in 0..=columns {
            let x = (2.0 * i as f64 * sw as f64 / columns as f64 - x_min as f64 - x_max as f64 - 1.0)
                / span;
            let [shift, stretch] = column(l.kind, x, l.bend / 100.0);
            profiles[2 * i] = (shift * l.content_height / plan.box_h) as f32;
            profiles[2 * i + 1] = (1.0 / stretch) as f32;
        }
    }

    let mut pixels = vec![0u8; w * hh * 4];
    let (mut x0, mut x1, mut y0, mut y1) = (w as i64, -1_i64, hh as i64, -1_i64);
    let (left, top) = (plan.left as f64, plan.top as f64);
    let (width, height) = (plan.width as f64, plan.height as f64);
    for y in 0..hh {
        let yy = top + (y as f64 + 0.5) * height / hh as f64;
        for x in 0..w {
            let xx = left + (x as f64 + 0.5) * width / w as f64;
            let z = g * xx + mm * yy + j;
            let unit = (a * xx + b * yy + f) / z;
            let u = unit * sw as f64 - 0.5;
            let mut sy = (d * xx + e * yy + k) / z;
            if warped && (0.0..1.0).contains(&unit) {
                let id = unit * columns as f64;
                let fl = id.floor();
                let idx = fl as usize * 2;
                let r = id - fl;
                let shift = profiles[idx] as f64 * (1.0 - r) + profiles[idx + 2] as f64 * r;
                let ratio = profiles[idx + 1] as f64 * (1.0 - r) + profiles[idx + 3] as f64 * r;
                sy = 0.5 + ((sy - 0.5) * fctr - shift) * ratio;
            }
            let v = sy * sh as f64 - 0.5;
            if !(u >= 0.0 && v >= 0.0 && u < (sw - 1) as f64 && v < (sh - 1) as f64) {
                continue;
            }
            let ix = u as usize;
            let iy = v as usize;
            let fx = u - ix as f64;
            let fy = v - iy as f64;
            let i = (iy * sw + ix) * 4;
            let t = i + 4 * sw;
            let wa = (1.0 - fx) * (1.0 - fy);
            let wb = fx * (1.0 - fy);
            let wc = (1.0 - fx) * fy;
            let wd = fx * fy;
            let alpha =
                wa * src[i + 3] as f64 + wb * src[i + 7] as f64 + wc * src[t + 3] as f64 + wd * src[t + 7] as f64;
            if alpha < 0.5 {
                continue;
            }
            if alpha > 8.0 {
                x0 = x0.min(x as i64);
                x1 = x1.max(x as i64);
                y0 = y0.min(y as i64);
                y1 = y1.max(y as i64);
            }
            let o = 4 * (y * w + x);
            let a8 = to_u8(alpha);
            pixels[o + 3] = a8;
            for c in 0..3 {
                let val = wa * src[i + c] as f64
                    + wb * src[i + 4 + c] as f64
                    + wc * src[t + c] as f64
                    + wd * src[t + 4 + c] as f64;
                pixels[o + c] = to_u8(val).min(a8);
            }
        }
    }
    let (mut out_left, mut out_top) = (left, top);
    if warped && l.quad.is_none() && x1 >= x0 {
        out_left = -((x0 + x1 + 1) as f64) * width / (2.0 * w as f64);
        out_top = -((y0 + y1 + 1) as f64) * height / (2.0 * hh as f64);
    }
    Ok(WarpOutput {
        pixels,
        out_w: plan.out_w,
        out_h: plan.out_h,
        left: out_left,
        top: out_top,
        width,
        height,
    })
}

/// Pintasan: rencana + warp dalam satu panggilan (sumber harus sudah berukuran sesuai [`plan`]).
pub fn warp(src: &[u8], src_w: u32, src_h: u32, l: &WarpLayout) -> Result<WarpOutput, EngineError> {
    let p = plan(l)?;
    if p.src_w != src_w || p.src_h != src_h {
        return Err(EngineError::InvalidDimensions);
    }
    warp_premultiplied(src, l, &p)
}
