//! Deteksi & pembersihan balon (port `bubbles.js` → objek `Balloons`).
//!
//! ## Kontrak Format Piksel: `Straight RGBA8`
//! Semua fungsi membaca/menulis buffer **`Straight RGBA8`** (`[R, G, B, A]`, `4 * w * h` byte,
//! selaras `ImageData.data`). Halaman komik umumnya opak sehingga identik dengan
//! `ARGB_8888` Android yang premultiplied.
//!
//! ## Aturan ROI Anti-Terpotong
//! `analyse` selalu memakai **jendela downsampled selebar halaman penuh**
//! (`step = ceil(W/820)`, tinggi maks 1800 baris sampel) sehingga garis balon tidak pernah
//! terpotong di sisi kiri/kanan. Bila komponen menyentuh tepi atas/bawah jendela padahal
//! halaman masih berlanjut, jendela ditandai `truncated` dan [`find`]/[`scan`] otomatis
//! mengulang dengan langkah downsample yang lebih besar (hingga satu jendela memuat seluruh
//! tinggi halaman). Semua koordinat (`x, y, w, h`, `outline`, `profile`) dikembalikan dalam
//! sistem koordinat **halaman asli** (offset jendela `oy` dan `(roiX, roiY)` sudah diterapkan).

use std::sync::atomic::AtomicBool;

use crate::cleaner::{detect_bubble, extrema_u8, BubbleCleanOptions, DetectedBubble, RoiRect};
use crate::repair::{
    repair_roi_with_alpha_mask_cancellable, RepairMethod, RepairOptions, RepairTargetMode,
    MAX_REPAIR_ROI_PIXELS,
};
use crate::{validate_rgba_buffer, EngineError};

/// Batas piksel halaman penuh (43 MP, selaras batas impor `.inkora`).
pub const MAX_PAGE_PIXELS: usize = 43_000_000;
/// Batas piksel satu ubin kerja `clean` (`3.000.000`, sama seperti JS).
pub const CLEAN_TILE_PIXELS: usize = 3_000_000;
/// Toleransi bawaan (`tol = 32` pada `Balloons`).
pub const DEFAULT_TOLERANCE: u8 = 32;
/// Jumlah chord profil lebar.
pub const PROFILE_LEN: usize = 41;
/// Langkah downsample maksimum saat eskalasi jendela terpotong.
const MAX_ESCALATED_STEP: usize = 8;

#[derive(Debug, Clone, Copy, PartialEq, Eq)]
pub enum BubbleKind {
    Dialog,
    Narration,
    Joined,
    Thought,
    System,
    /// Tidak dihasilkan deteksi otomatis; disediakan untuk pilihan manual di UI.
    Sfx,
}

impl BubbleKind {
    pub fn code(self) -> i32 {
        match self {
            Self::Dialog => 0,
            Self::Narration => 1,
            Self::Joined => 2,
            Self::Thought => 3,
            Self::System => 4,
            Self::Sfx => 5,
        }
    }
    pub fn from_code(c: i32) -> Option<Self> {
        Some(match c {
            0 => Self::Dialog,
            1 => Self::Narration,
            2 => Self::Joined,
            3 => Self::Thought,
            4 => Self::System,
            5 => Self::Sfx,
            _ => return None,
        })
    }
    pub fn name(self) -> &'static str {
        match self {
            Self::Dialog => "dialog",
            Self::Narration => "narration",
            Self::Joined => "joined",
            Self::Thought => "thought",
            Self::System => "system",
            Self::Sfx => "sfx",
        }
    }
}

#[derive(Debug, Clone, Copy, PartialEq, Eq)]
pub enum BubbleShape {
    Oval,
    Rect,
}

/// Uji keanggotaan separuh-bidang untuk balon yang menyatu (`group.test`).
#[derive(Debug, Clone, Copy, PartialEq)]
enum CutTest {
    All,
    /// `cross(a, b, p) < 0` bila `negative`, selain itu `>= 0`.
    Plane { a: [f64; 2], b: [f64; 2], negative: bool },
    /// Celah putih vertikal: `x < cut` bila `left`, selain itu `x >= cut`.
    VCut { cut: f64, left: bool },
}

#[inline]
fn cross(a: [f64; 2], b: [f64; 2], c: [f64; 2]) -> f64 {
    (b[0] - a[0]) * (c[1] - a[1]) - (b[1] - a[1]) * (c[0] - a[0])
}

impl CutTest {
    fn test(&self, x: f64, y: f64) -> bool {
        match *self {
            Self::All => true,
            Self::Plane { a, b, negative } => {
                let c = cross(a, b, [x, y]);
                if negative {
                    c < 0.0
                } else {
                    c >= 0.0
                }
            }
            Self::VCut { cut, left } => {
                if left {
                    x < cut
                } else {
                    x >= cut
                }
            }
        }
    }
}

#[derive(Debug, Clone)]
struct Group {
    test: CutTest,
    tips: Option<[[f64; 2]; 2]>,
    rect: Option<[f64; 4]>,
}

/// Satu balon/panel hasil deteksi beserta mask keanggotaannya (koordinat halaman asli).
#[derive(Debug, Clone)]
pub struct Balloon {
    pub kind: BubbleKind,
    pub shape: BubbleShape,
    /// Titik tengah optik dan ukuran kotak teks (koordinat halaman).
    pub x: f64,
    pub y: f64,
    pub w: f64,
    pub h: f64,
    /// Warna rata-rata latar (`[255,255,255]` balon, `[36,157,198]` panel sistem).
    pub color: [u8; 3],
    /// Profil lebar 41 chord `0..=100`, bila tersedia.
    pub profile: Option<Vec<u8>>,
    /// Kontur luar (koordinat halaman), `None` untuk panel sistem.
    pub outline: Option<Vec<[f64; 2]>>,
    /// Panel sistem yang masih memuat tulisan kontras tinggi (boleh dibersihkan).
    pub inscribed: bool,
    ox: f64,
    ot: f64,
    step: f64,
    a: usize,
    b: usize,
    stride: usize,
    mask: Vec<u8>,
    test: CutTest,
}

impl Balloon {
    /// Port `item.contains(x, y)`.
    pub fn contains(&self, x: f64, y: f64) -> bool {
        let i = ((x - self.ox) / self.step).floor();
        let j = ((y - self.ot) / self.step).floor();
        if i < 0.0 || j < 0.0 || i >= self.a as f64 || j >= self.b as f64 {
            return false;
        }
        let (iu, ju) = (i as usize, j as usize);
        self.mask[(ju + 1) * self.stride + iu + 1] != 2 && self.test.test(i + 0.5, j + 0.5)
    }

    /// `false` untuk panel sistem tanpa tulisan (JS: `apply()` mengembalikan 0).
    pub fn is_cleanable(&self) -> bool {
        !(self.kind == BubbleKind::System && !self.inscribed)
    }

    /// Luminans latar `r*.3 + g*.59 + b*.11` (aturan teks putih bila `< 88`).
    pub fn background_luminance(&self) -> f64 {
        self.color[0] as f64 * 0.3 + self.color[1] as f64 * 0.59 + self.color[2] as f64 * 0.11
    }

    pub fn prefers_light_text(&self) -> bool {
        self.background_luminance() < 88.0
    }

    /// Kotak batas pada koordinat halaman (`x`, `y`, `w`, `h` bulat ke bawah/atas).
    pub fn bounding_box(&self) -> (f64, f64, f64, f64) {
        (self.x - self.w / 2.0, self.y - self.h / 2.0, self.w, self.h)
    }
}

// ---------------------------------------------------------------------------------------------
// Jendela analisis (downsample)
// ---------------------------------------------------------------------------------------------

struct Window {
    step: usize,
    w: usize,
    h: usize,
    oy: usize,
    l: Vec<u8>,
    blue: Vec<u8>,
    paper: Vec<u8>,
    shade: Vec<u8>,
}

fn base_step(page_w: usize) -> usize {
    page_w.div_ceil(820).max(1)
}

fn build_window(
    page: &[u8],
    pw: usize,
    ph: usize,
    py: f64,
    step_min: usize,
) -> Result<Window, EngineError> {
    let step = base_step(pw).max(step_min);
    let w = pw / step;
    let h = (ph / step).min(1800);
    if w == 0 || h == 0 {
        return Err(EngineError::InvalidDimensions);
    }
    let max_oy = (ph - h * step) as f64;
    let oy = ((py - (h * step) as f64 / 2.0 + 0.5).floor()).clamp(0.0, max_oy) as usize;
    let n = w * h;
    let mut l = vec![0u8; n];
    let mut blue = vec![0u8; n];
    let mut paper = vec![0u8; n];
    let mut shade = vec![0u8; n];
    let s = (step * step) as f64;
    for j in 0..h {
        for i in 0..w {
            let mut min = 255.0_f64;
            let (mut r, mut g, mut b) = (0u32, 0u32, 0u32);
            for yy in 0..step {
                let row = (oy + j * step + yy) * pw + i * step;
                for xx in 0..step {
                    let k = (row + xx) * 4;
                    let (pr, pg, pb, pa) = (page[k], page[k + 1], page[k + 2], page[k + 3]);
                    let a = if pa < 145 {
                        0.0
                    } else {
                        (pr as f64 + pg as f64 * 2.0 + pb as f64) * 0.25
                    };
                    if a < min {
                        min = a;
                    }
                    r += pr as u32;
                    g += pg as u32;
                    b += pb as u32;
                }
            }
            let p = j * w + i;
            let (rf, gf, bf) = (r as f64, g as f64, b as f64);
            l[p] = min as u8;
            paper[p] = u8::from(rf.min(gf).min(bf) > 231.0 * s);
            shade[p] = ((rf + gf * 2.0 + bf) / (4.0 * s)) as u8;
            blue[p] = u8::from(bf - rf > 31.0 * s && gf - rf > 12.0 * s && bf > 105.0 * s && gf > 47.0 * s);
        }
    }
    Ok(Window { step, w, h, oy, l, blue, paper, shade })
}

/// Hasil `analyse`: daftar balon (terurut luas menurun) pada satu jendela.
pub struct Analysis {
    pub oy: usize,
    /// Tinggi jendela dalam piksel halaman (`h * step`).
    pub height: usize,
    pub step: usize,
    pub items: Vec<Balloon>,
    /// Ada komponen yang menyentuh tepi atas/bawah jendela padahal halaman berlanjut.
    pub truncated: bool,
    page_w: usize,
    page_h: usize,
    tol: u8,
    win: Window,
    sealed: bool,
}

impl Analysis {
    /// `cache.has(x, y)`.
    pub fn has(&self, x: f64, y: f64) -> Option<usize> {
        self.items.iter().position(|v| v.contains(x, y))
    }

    /// Ulang pencarian komponen dengan penutupan celah 1-piksel (`cache.seal()`).
    fn seal(&mut self) {
        if self.sealed {
            return;
        }
        self.sealed = true;
        let mut items = std::mem::take(&mut self.items);
        let mut truncated = self.truncated;
        components(
            &self.win,
            self.page_w,
            self.page_h,
            self.tol,
            false,
            true,
            &mut items,
            &mut truncated,
        );
        self.items = items;
        self.truncated = truncated;
    }
}

fn trim(arr: &[i32], ratio: f64) -> (usize, usize) {
    let max = arr.iter().copied().max().unwrap_or(0) as f64;
    let first = arr.iter().position(|&x| x as f64 >= ratio * max).unwrap_or(0);
    let last = arr.iter().rposition(|&x| x as f64 >= ratio * max).unwrap_or(arr.len().saturating_sub(1));
    (first, last)
}

#[allow(clippy::too_many_arguments, clippy::needless_range_loop)]
fn components(
    win: &Window,
    _page_w: usize,
    page_h: usize,
    tol: u8,
    sys: bool,
    seal: bool,
    all: &mut Vec<Balloon>,
    truncated: &mut bool,
) {
    let (w, h, step) = (win.w, win.h, win.step);
    let n = w * h;
    let cutoff = (210.0 - tol as f64).clamp(120.0, 206.0) as u8;
    let at = |i: isize| -> bool { i >= 0 && (i as usize) < n && win.l[i as usize] >= cutoff };
    let mut tag = vec![0u8; n];
    for i in 0..n {
        tag[i] = if sys {
            win.blue[i]
        } else {
            let ii = i as isize;
            let base = win.l[i] >= cutoff;
            u8::from(
                base && (!seal
                    || (at(ii - 1) && at(ii + 1) && at(ii - w as isize) && at(ii + w as isize))),
            )
        };
    }
    let mut q = vec![0i32; n];
    for i in 0..n {
        if tag[i] == 0 {
            continue;
        }
        let (mut x0, mut y0, mut x1, mut y1) = (w, h, 0usize, 0usize);
        let mut tail = 0usize;
        tag[i] = 0;
        q[tail] = i as i32;
        tail += 1;
        let mut k = 0;
        while k < tail {
            let p = q[k] as usize;
            k += 1;
            let (x, y) = (p % w, p / w);
            x0 = x0.min(x);
            x1 = x1.max(x);
            y0 = y0.min(y);
            y1 = y1.max(y);
            let mut visit = |pp: usize| {
                if tag[pp] != 0 {
                    tag[pp] = 0;
                    q[tail] = pp as i32;
                    tail += 1;
                }
            };
            if x > 0 {
                visit(p - 1);
            }
            if x < w - 1 {
                visit(p + 1);
            }
            if y > 0 {
                visit(p - w);
            }
            if y < h - 1 {
                visit(p + w);
            }
        }
        let a = x1 - x0 + 1;
        let b = y1 - y0 + 1;
        let (af, bf) = (a as f64, b as f64);
        // Komponen yang menyentuh tepi jendela dibuang; tandai bila tepi atas/bawah
        // bukan tepi halaman sebenarnya (kandidat balon terpotong).
        if ((y0 < 1 && win.oy > 0) || (y1 >= h - 1 && win.oy + h * step + step < page_h))
            && tail >= 155
            && a >= 14
        {
            *truncated = true;
        }
        if x0 < 1
            || y0 < 1
            || x1 >= w - 1
            || y1 >= h - 1
            || a < 14
            || b < 12
            || tail < 155
            || (tail as f64) < af * bf * 0.24
            || af / bf > 8.0
            || bf / af > 6.0
        {
            continue;
        }
        if sys && ((tail as f64) < 0.32 * af * bf || af < bf * 0.65 || a < 38) {
            continue;
        }
        let stride = a + 2;
        let mut mask = vec![0u8; stride * (b + 2)];
        for kk in 0..tail {
            let p = q[kk] as usize;
            mask[(p / w - y0 + 1) * stride + p % w - x0 + 1] = 1;
        }
        // Penelusuran batas searah jarum jam.
        let mut contour: Vec<[f64; 2]> = Vec::new();
        let dx = [1i64, 0, -1, 0];
        let dy = [0i64, 1, 0, -1];
        let right: [i64; 4] = [0, -1, -(stride as i64) - 1, -(stride as i64)];
        let su = (i % w - x0) as i64;
        let (mut u, mut v, mut dir) = (su, 0i64, 0usize);
        let mget = |idx: i64| -> u8 {
            if idx < 0 {
                0
            } else {
                mask.get(idx as usize).copied().unwrap_or(0)
            }
        };
        loop {
            contour.push([u as f64, v as f64]);
            u += dx[dir];
            v += dy[dir];
            let p = (v + 1) * stride as i64 + u + 1;
            if mget(p + right[dir]) == 0 {
                dir = (dir + 1) % 4;
            } else if mget(p + right[(dir + 3) % 4]) != 0 {
                dir = (dir + 3) % 4;
            }
            if !((u != su || v != 0 || dir != 0) && contour.len() < tail * 4) {
                break;
            }
        }
        if contour.len() > 12 * (a + b) {
            continue;
        }
        // Flood pada mask: 2 = latar luar, 3 = pulau seni dalam balon.
        let mut queue = vec![0usize; mask.len()];
        let flood = |mask: &mut Vec<u8>, queue: &mut Vec<usize>, seed: usize, label: u8| -> usize {
            let mut t = 0usize;
            if mask[seed] == 0 {
                queue[t] = seed;
                t += 1;
                mask[seed] = label;
            }
            let mut j = 0;
            while j < t {
                let p = queue[j];
                j += 1;
                let mut add = |pp: usize, mask: &mut Vec<u8>| {
                    if mask[pp] == 0 {
                        queue[t] = pp;
                        t += 1;
                        mask[pp] = label;
                    }
                };
                #[allow(clippy::manual_is_multiple_of)]
                if p % stride != 0 {
                    add(p - 1, mask);
                }
                if p % stride < stride - 1 {
                    add(p + 1, mask);
                }
                if p >= stride {
                    add(p - stride, mask);
                }
                if p + stride < mask.len() {
                    add(p + stride, mask);
                }
            }
            t
        };
        flood(&mut mask, &mut queue, 0, 2);
        if !sys {
            let mut largest = 0usize;
            for j in 0..mask.len() {
                if mask[j] == 0 {
                    largest = largest.max(flood(&mut mask, &mut queue, j, 3));
                }
            }
            if largest as f64 > af * bf * 0.21 {
                continue;
            }
        }
        let mut groups = partition(&contour, af, bf, sys, &mask, stride);
        if groups.len() == 2 && groups[0].rect.is_none() {
            if let Some([ta, tb]) = groups[0].tips {
                if (ta[0] - tb[0]).abs() < af * 0.18 && (ta[1] - tb[1]).abs() > bf * 0.4 {
                    let uu = ta[1].min(tb[1]) + 2.0;
                    let vv = ta[1].max(tb[1]) - 2.0;
                    let mid = (ta[0] + tb[0]) / 2.0;
                    let mut cut = -1i64;
                    let mut score = f64::INFINITY;
                    let band = ((af * 0.012).floor() as i64).max(2);
                    let radius = (af * 0.10).floor() as i64;
                    let mut coverage = vec![0i32; a];
                    let lo = ((mid - radius as f64 - band as f64).floor() as i64).max(0);
                    let hi = ((a as f64 - 1.0).min(mid + radius as f64 + band as f64)).floor() as i64;
                    for ci in lo..=hi {
                        let mut j = uu as i64;
                        while (j as f64) <= vv {
                            let idx = (j as usize + y0) * w + ci as usize + x0;
                            coverage[ci as usize] += i32::from(win.shade[idx] < 190);
                            j += 1;
                        }
                    }
                    let lo2 = band.max((mid - radius as f64).floor() as i64);
                    let hi2 = ((a as i64 - band - 1) as f64).min(mid + radius as f64).floor() as i64;
                    for ci in lo2..=hi2 {
                        let mut value = (ci as f64 - mid).abs() / af;
                        for j in -band..=band {
                            value += coverage[(ci + j) as usize] as f64;
                        }
                        if value < score {
                            cut = ci;
                            score = value;
                        }
                    }
                    if cut > 0 && score < 0.01 * (vv - uu) {
                        groups[0].test = CutTest::VCut { cut: cut as f64, left: true };
                        groups[1].test = CutTest::VCut { cut: cut as f64, left: false };
                    }
                }
            }
        }
        let group_count = groups.len();
        for g in &groups {
            let (mut lo, mut hi, mut left, mut rgt) = (b, 0usize, a, 0usize);
            let (mut count, mut bright, mut ink) = (0usize, 0usize, 0usize);
            let (mut spokes, mut samples, mut black, mut pulses, mut seen) =
                (0usize, 0usize, 0usize, 0usize, 0usize);
            let mut rows = vec![0i32; b];
            let mut cols = vec![0i32; a];
            for y in 0..b {
                let (mut l, mut r) = (a as i64, -1i64);
                for x in 0..a {
                    if mask[(y + 1) * stride + x + 1] != 1 || !g.test.test(x as f64 + 0.5, y as f64 + 0.5) {
                        continue;
                    }
                    l = l.min(x as i64);
                    r = x as i64;
                }
                if l > r {
                    continue;
                }
                for x in l as usize..=r as usize {
                    if g.test.test(x as f64 + 0.5, y as f64 + 0.5) {
                        let p = (y + y0) * w + x + x0;
                        count += 1;
                        cols[x] += 1;
                        rows[y] += 1;
                        bright += win.paper[p] as usize;
                        ink += usize::from(win.shade[p] < 115);
                        left = left.min(x);
                        rgt = rgt.max(x);
                        lo = lo.min(y);
                        hi = hi.max(y);
                    }
                }
                if y as f64 > bf * 0.2 && (y as f64) < bf * 0.72 {
                    for (j, sign) in [(l, -1i64), (r, 1i64)] {
                        let mut hits = 0usize;
                        let kmax = 5.max((af * 0.07).ceil() as i64);
                        for k in 1..=kmax {
                            let xx = x0 as i64 + j + sign * k;
                            if xx < 0 || xx >= w as i64 {
                                break;
                            }
                            let idx = (y0 + y) * w + xx as usize;
                            if win.l[idx] < 160 {
                                hits += 1;
                            }
                            black += usize::from(win.shade[idx] < 55);
                            if k > 3 {
                                seen += 1;
                                if let Some(&below) = win.shade.get(idx + w) {
                                    pulses += usize::from(
                                        (win.shade[idx] as i32 - below as i32).abs() > 34,
                                    );
                                }
                            }
                        }
                        samples += 1;
                        spokes += usize::from(hits as f64 >= 4.0_f64.max(af * 0.035));
                    }
                }
            }
            let cf = count as f64;
            let span_area = (hi as f64 - lo as f64 + 1.0) * (rgt as f64 - left as f64 + 1.0);
            if count < 160 || (!sys && (bright as f64) < cf * 0.31) || cf < span_area * 0.42 {
                continue;
            }
            if sys && cf < af * bf * 0.69 {
                continue;
            }
            let inscribed = sys && bright as f64 >= cf * 0.008 && ink as f64 >= cf * 0.01;
            if sys && !inscribed {
                let (mut upper, mut lower) = (0i64, 0i64);
                for j in 2..=8 {
                    let px = x0 + (af * j as f64 / 10.0).floor() as usize;
                    upper += win.shade[(y0 + (bf * 0.22).floor() as usize) * w + px] as i64;
                    lower += win.shade[(y0 + (bf * 0.80).floor() as usize) * w + px] as i64;
                }
                if cf < af * bf * 0.78 || ((upper - lower).abs() as f64) < 7.0 * 38.0 {
                    continue;
                }
            }
            let (mut xl, mut xr) = trim(&cols, 0.28);
            let (mut yt, mut yb) = trim(&rows, 0.28);
            let is_rect = g.rect.is_some() || cf > span_area * 0.94;
            let radiating = !sys
                && group_count == 1
                && !is_rect
                && pulses as f64 > seen as f64 * 0.145
                && spokes as f64 > samples as f64 * 0.56
                && (black as f64) < samples as f64 * af * 0.045;
            if sys {
                let t1 = trim(&cols, 0.6);
                xl = t1.0;
                xr = t1.1;
                let t2 = trim(&rows, 0.6);
                yt = t2.0;
                yb = t2.1;
            }
            let (mut fxl, mut fyt, mut fxr, mut fyb) = (xl as f64, yt as f64, xr as f64, yb as f64);
            if let Some([rl, rt, rr, rb]) = g.rect {
                fxl = rl;
                fyt = rt;
                fxr = rr;
                fyb = rb;
            }
            let kind = if sys {
                BubbleKind::System
            } else if is_rect {
                BubbleKind::Narration
            } else if group_count > 1 {
                BubbleKind::Joined
            } else if radiating {
                BubbleKind::Thought
            } else {
                BubbleKind::Dialog
            };
            let stepf = step as f64;
            let ox = (x0 * step) as f64;
            let ot = (win.oy + y0 * step) as f64;
            let mut item = Balloon {
                kind,
                shape: if sys || is_rect { BubbleShape::Rect } else { BubbleShape::Oval },
                x: ox + (fxl + fxr + 1.0) * stepf / 2.0,
                y: ot + (fyt + fyb + 1.0) * stepf / 2.0,
                w: (fxr - fxl + 1.0) * stepf,
                h: (fyb - fyt + 1.0) * stepf,
                color: if sys { [36, 157, 198] } else { [255, 255, 255] },
                profile: None,
                outline: None,
                inscribed,
                ox,
                ot,
                step: stepf,
                a,
                b,
                stride,
                mask: mask.clone(),
                test: g.test,
            };
            if all
                .iter()
                .any(|v| v.contains(item.x, item.y) && v.w * v.h > item.w * item.h * 1.8)
            {
                continue;
            }
            if !sys {
                refine(&mut item, is_rect);
                item.outline = Some(boundary(&contour, g, ox, ot, stepf));
            }
            all.push(item);
        }
    }
}

fn refine(item: &mut Balloon, rect: bool) {
    let step = item.step;
    let snapshot = item.clone();
    let contains = |x: f64, y: f64| snapshot.contains(x, y);
    fn center(item: &mut Balloon, axis_y: bool, step: f64, contains: &dyn Fn(f64, f64) -> bool) {
        let (extent, across, base_a, base_b) = if axis_y {
            (item.h, item.w, item.y, item.x)
        } else {
            (item.w, item.h, item.x, item.y)
        };
        let ok = |t: f64, u: f64| if axis_y { contains(t, u) } else { contains(u, t) };
        let mut mids: Vec<f64> = Vec::new();
        for j in -12..=12 {
            let t = base_b + across * j as f64 / 40.0;
            if !ok(t, base_a) {
                continue;
            }
            let (mut l, mut r) = (base_a, base_a);
            while l > base_a - extent * 0.65 && ok(t, l - step) {
                l -= step;
            }
            while r < base_a + extent * 0.65 && ok(t, r + step) {
                r += step;
            }
            if r - l > extent * 0.48 {
                mids.push((l + r) / 2.0);
            }
        }
        if mids.len() >= 7 {
            mids.sort_by(|a, b| a.partial_cmp(b).unwrap_or(std::cmp::Ordering::Equal));
            let d = (mids[mids.len() >> 1] - base_a).clamp(-extent * 0.09, extent * 0.09);
            if axis_y {
                item.y += d;
            } else {
                item.x += d;
            }
        }
    }
    if !rect {
        center(item, false, step, &contains);
        center(item, true, step, &contains);
        center(item, false, step, &contains);
    }
    let mut profile = Vec::with_capacity(PROFILE_LEN);
    for j in -20..=20 {
        let y = item.y + item.h * j as f64 / 40.0;
        let mut d = 0.0;
        while d < item.w * 0.5 && contains(item.x - d, y) && contains(item.x + d, y) {
            d += step;
        }
        let v = ((2.0 * d - step) * 100.0 / item.w + 0.5).floor();
        profile.push(v.clamp(0.0, 100.0) as u8);
    }
    if profile[20] >= 40 {
        item.profile = Some(profile);
    }
}

fn boundary(points: &[[f64; 2]], group: &Group, ox: f64, oy: f64, step: f64) -> Vec<[f64; 2]> {
    let path: Vec<[f64; 2]> = if group.tips.is_some() {
        let mut path = Vec::new();
        for i in 0..points.len() {
            let p = points[i];
            let q = points[(i + 1) % points.len()];
            let ok = group.test.test(p[0], p[1]);
            if ok {
                path.push(p);
            }
            if ok != group.test.test(q[0], q[1]) {
                path.push([(p[0] + q[0]) / 2.0, (p[1] + q[1]) / 2.0]);
            }
        }
        path
    } else {
        points.to_vec()
    };
    let skip = path.len().div_ceil(460).max(1);
    path.iter()
        .enumerate()
        .filter(|(i, _)| i % skip == 0)
        .map(|(_, p)| [ox + p[0] * step, oy + p[1] * step])
        .collect()
}

fn single_group() -> Vec<Group> {
    vec![Group { test: CutTest::All, tips: None, rect: None }]
}

#[derive(Clone, Copy)]
struct Defect {
    depth: f64,
    tip: [f64; 2],
    a: [f64; 2],
    b: [f64; 2],
}

fn partition(pts: &[[f64; 2]], w: f64, h: f64, sys: bool, mask: &[u8], stride: usize) -> Vec<Group> {
    if sys || pts.len() < 3 {
        return single_group();
    }
    let n = pts.len();
    let m = w.min(h);
    let mut p: Vec<(f64, f64, usize)> = pts.iter().enumerate().map(|(i, t)| (t[0], t[1], i)).collect();
    p.sort_by(|a, b| {
        a.0.partial_cmp(&b.0)
            .unwrap_or(std::cmp::Ordering::Equal)
            .then(a.1.partial_cmp(&b.1).unwrap_or(std::cmp::Ordering::Equal))
    });
    fn half(list: &[(f64, f64, usize)]) -> Vec<(f64, f64, usize)> {
        let mut a: Vec<(f64, f64, usize)> = Vec::new();
        for &t in list {
            while a.len() >= 2 {
                let (p0, p1) = (a[a.len() - 2], a[a.len() - 1]);
                if cross([p0.0, p0.1], [p1.0, p1.1], [t.0, t.1]) <= 0.0 {
                    a.pop();
                } else {
                    break;
                }
            }
            a.push(t);
        }
        a.pop();
        a
    }
    let mut hull = half(&p);
    p.reverse();
    hull.extend(half(&p));
    let mut defects: Vec<Defect> = Vec::new();
    for i in 0..hull.len() {
        let ha = hull[i];
        let hb = hull[(i + 1) % hull.len()];
        let (pa, pb) = ([ha.0, ha.1], [hb.0, hb.1]);
        let dist = ((pb[0] - pa[0]).powi(2) + (pb[1] - pa[1]).powi(2)).sqrt();
        if dist < m * 0.12 {
            continue;
        }
        let mut depth = 0.0;
        let mut tip = [0.0, 0.0];
        let mut j = ha.2;
        while j != hb.2 {
            let d = cross(pa, pb, pts[j]) / dist;
            if d > depth {
                depth = d;
                tip = pts[j];
            }
            j = (j + 1) % n;
        }
        if depth > m * 0.035 {
            defects.push(Defect { depth, tip, a: pa, b: pb });
        }
    }
    defects.sort_by(|a, b| b.depth.partial_cmp(&a.depth).unwrap_or(std::cmp::Ordering::Equal));
    defects.truncate(8);
    if defects.first().is_some_and(|d| d.depth > m * 0.62) {
        return Vec::new();
    }
    for di in 0..defects.len() {
        for ei in 0..defects.len() {
            if di == ei {
                continue;
            }
            let (d, e) = (defects[di], defects[ei]);
            let (a, b) = if e.tip[0] < d.tip[0] { (e.tip, d.tip) } else { (d.tip, e.tip) };
            let dd = ((a[0] - b[0]).powi(2) + (a[1] - b[1]).powi(2)).sqrt();
            if dd < m * 0.065 || dd > m * 0.93 {
                continue;
            }
            let l = [d.b[0] - d.a[0], d.b[1] - d.a[1]];
            let r = [e.b[0] - e.a[0], e.b[1] - e.a[1]];
            if l[0] * r[0] + l[1] * r[1] > -0.38 * l[0].hypot(l[1]) * r[0].hypot(r[1]) {
                continue;
            }
            let mut cnt = 0usize;
            let mut i = 0;
            while i < n {
                cnt += usize::from(cross(a, b, pts[i]) < 0.0);
                i += 3;
            }
            if (cnt * 3) as f64 > n as f64 * 0.81 || ((cnt * 3) as f64) < n as f64 * 0.19 {
                continue;
            }
            let sq = [d, e].iter().all(|f| {
                ((f.tip[0] - f.a[0]).abs() < w * 0.025 && (f.tip[1] - f.b[1]).abs() < h * 0.025)
                    || ((f.tip[0] - f.b[0]).abs() < w * 0.025 && (f.tip[1] - f.a[1]).abs() < h * 0.025)
            });
            let mut open = 0;
            for k in 1..20 {
                let x = (a[0] + (b[0] - a[0]) * k as f64 / 20.0).floor() as i64;
                let y = (a[1] + (b[1] - a[1]) * k as f64 / 20.0).floor() as i64;
                let idx = (y + 1) * stride as i64 + x + 1;
                let v = if idx < 0 { 0 } else { mask.get(idx as usize).copied().unwrap_or(0) };
                if v != 2 {
                    open += 1;
                }
            }
            if open < 17 {
                continue;
            }
            let nx = (a[1] - b[1]) / dd;
            let ny = (b[0] - a[0]) / dd;
            let units = m;
            let zero = w.hypot(h).ceil() as i64 + 1;
            let mut bins = vec![0u32; (2 * zero + 1) as usize];
            let (wi, hi) = (w as usize, h as usize);
            for y in 0..hi {
                for x in 0..wi {
                    if mask[(y + 1) * stride + x + 1] == 2 {
                        continue;
                    }
                    let j = zero
                        + ((x as f64 + 0.5 - a[0]) * nx + (y as f64 + 0.5 - a[1]) * ny + 0.5).floor() as i64;
                    if j >= 0 && (j as usize) < bins.len() {
                        bins[j as usize] += 1;
                    }
                }
            }
            let mut peaks = [0.0_f64; 2];
            let per = ((units * 0.025).floor() as i64).max(2);
            for s in [-1i64, 1] {
                let mut offset = per * 2;
                while offset < zero - per {
                    let mut span = 0u64;
                    for k in -per..=per {
                        let idx = zero + s * offset + k;
                        if idx >= 0 && (idx as usize) < bins.len() {
                            span += bins[idx as usize] as u64;
                        }
                    }
                    let slot = ((s + 1) / 2) as usize;
                    peaks[slot] = peaks[slot].max(span as f64 / (2 * per + 1) as f64);
                    offset += per;
                }
            }
            if peaks[0].min(peaks[1]) < dd * 1.14 {
                return single_group();
            }
            let mut boxes: Vec<[f64; 4]> = Vec::new();
            if sq {
                let t = a[1].min(b[1]);
                let u = a[1].max(b[1]);
                boxes = if a[1] > b[1] {
                    vec![[0.0, 0.0, b[0] - 1.0, u - 1.0], [a[0], t, w - 1.0, h - 1.0]]
                } else {
                    vec![[0.0, t, b[0] - 1.0, h - 1.0], [a[0], 0.0, w - 1.0, u - 1.0]]
                };
            }
            return [-1i32, 1]
                .iter()
                .map(|&sign| Group {
                    test: CutTest::Plane { a, b, negative: sign < 0 },
                    tips: Some([a, b]),
                    rect: boxes
                        .iter()
                        .find(|bx| {
                            sign as f64 * cross(a, b, [(bx[0] + bx[2]) / 2.0, (bx[1] + bx[3]) / 2.0]) > 0.0
                        })
                        .copied(),
                })
                .collect();
        }
    }
    single_group()
}

fn check_page(page: &[u8], pw: u32, ph: u32) -> Result<(usize, usize), EngineError> {
    validate_rgba_buffer(page.len(), pw, ph, Some(MAX_PAGE_PIXELS))?;
    Ok((pw as usize, ph as usize))
}

fn analyse_with(
    page: &[u8],
    pw: usize,
    ph: usize,
    py: f64,
    tol: u8,
    step_min: usize,
    cancel: Option<&AtomicBool>,
) -> Result<Analysis, EngineError> {
    crate::batch::check_cancel(cancel)?;
    let win = build_window(page, pw, ph, py, step_min)?;
    crate::batch::check_cancel(cancel)?;
    let mut items = Vec::new();
    let mut truncated = false;
    components(&win, pw, ph, tol, true, false, &mut items, &mut truncated);
    crate::batch::check_cancel(cancel)?;
    components(&win, pw, ph, tol, false, false, &mut items, &mut truncated);
    items.sort_by(|a, b| (b.w * b.h).partial_cmp(&(a.w * a.h)).unwrap_or(std::cmp::Ordering::Equal));
    Ok(Analysis {
        oy: win.oy,
        height: win.h * win.step,
        step: win.step,
        items,
        truncated,
        page_w: pw,
        page_h: ph,
        tol,
        win,
        sealed: false,
    })
}

/// Port `Balloons.analyse(ctx, px, py, tol)` pada buffer halaman `Straight RGBA8`.
pub fn analyse(page: &[u8], pw: u32, ph: u32, py: f64, tol: u8) -> Result<Analysis, EngineError> {
    let (w, h) = check_page(page, pw, ph)?;
    analyse_with(page, w, h, py, tol, 1, None)
}

/// Langkah downsample yang membuat satu jendela memuat seluruh tinggi halaman (bila wajar).
fn escalated_step(pw: usize, ph: usize, current: usize) -> Option<usize> {
    let s = ph.div_ceil(1800).max(base_step(pw));
    (s > current && s <= MAX_ESCALATED_STEP).then_some(s)
}

/// Port `Balloons.find(ctx, x, y, tol)` + percobaan ulang `seal` + eskalasi jendela terpotong.
pub fn find(page: &[u8], pw: u32, ph: u32, x: f64, y: f64, tol: u8) -> Result<Option<Balloon>, EngineError> {
    find_cancellable(page, pw, ph, x, y, tol, None)
}

/// Varian [`find`] dengan dukungan pembatalan kooperatif.
pub fn find_cancellable(
    page: &[u8],
    pw: u32,
    ph: u32,
    x: f64,
    y: f64,
    tol: u8,
    cancel: Option<&AtomicBool>,
) -> Result<Option<Balloon>, EngineError> {
    let (w, h) = check_page(page, pw, ph)?;
    let mut an = analyse_with(page, w, h, y, tol, 1, cancel)?;
    let mut hit = an.has(x, y);
    if hit.is_none() {
        crate::batch::check_cancel(cancel)?;
        an.seal();
        hit = an.has(x, y);
    }
    if hit.is_none() && an.truncated {
        if let Some(step) = escalated_step(w, h, an.step) {
            let mut big = analyse_with(page, w, h, y, tol, step, cancel)?;
            hit = big.has(x, y);
            if hit.is_none() {
                crate::batch::check_cancel(cancel)?;
                big.seal();
                hit = big.has(x, y);
            }
            return Ok(hit.map(|i| big.items.swap_remove(i)));
        }
    }
    Ok(hit.map(|i| an.items.swap_remove(i)))
}

/// Kotak area pemindaian (`box` pada `Balloons.scan`): titik tengah dan ukuran.
#[derive(Debug, Clone, Copy, PartialEq)]
pub struct ScanBox {
    pub x: f64,
    pub y: f64,
    pub w: f64,
    pub h: f64,
}

/// Port `Balloons.scan(ctx, box, tol)`.
pub fn scan(page: &[u8], pw: u32, ph: u32, bx: ScanBox, tol: u8) -> Result<Vec<Balloon>, EngineError> {
    scan_cancellable(page, pw, ph, bx, tol, None)
}

/// Varian [`scan`] dengan dukungan pembatalan kooperatif.
pub fn scan_cancellable(
    page: &[u8],
    pw: u32,
    ph: u32,
    bx: ScanBox,
    tol: u8,
    cancel: Option<&AtomicBool>,
) -> Result<Vec<Balloon>, EngineError> {
    let (w, h) = check_page(page, pw, ph)?;
    let step = base_step(w);
    let height = (h as f64).min((step * 1800) as f64);
    let top = bx.y - bx.h / 2.0;
    let bottom = top + bx.h;
    let mut found: Vec<Balloon> = Vec::new();
    let mut any_truncated = false;
    let wf = w as f64;

    let consider = |items: Vec<Balloon>, found: &mut Vec<Balloon>| {
        for b in items {
            if (b.x - bx.x).abs() > bx.w / 2.0 || (b.y - bx.y).abs() > bx.h / 2.0 || b.w * b.h < wf * wf * 0.0012 {
                continue;
            }
            if b.kind == BubbleKind::Thought {
                let too_thin = b.profile.as_ref().is_none_or(|p| p.iter().map(|&v| v as u32).sum::<u32>() < 45 * 41)
                    || (b.w > 3.0 * b.h && b.h < wf * 0.045);
                if too_thin {
                    continue;
                }
            }
            if !found
                .iter()
                .any(|v| (b.x - v.x).hypot(b.y - v.y) < b.w.min(b.h) * 0.22)
            {
                found.push(b);
            }
        }
    };

    let mut y = top;
    let advance = (height * 0.6).max(1.0);
    while y < bottom {
        let a = analyse_with(page, w, h, (y + height * 0.3).min((y + bottom) / 2.0), tol, 1, cancel)?;
        any_truncated |= a.truncated;
        let (oy, hh) = (a.oy, a.height);
        consider(a.items, &mut found);
        if (oy + hh) as f64 >= bottom - 1.0 {
            break;
        }
        y += advance;
    }
    if any_truncated {
        if let Some(es) = escalated_step(w, h, step) {
            let a = analyse_with(page, w, h, bx.y, tol, es, cancel)?;
            consider(a.items, &mut found);
        }
    }
    let keep: Vec<bool> = (0..found.len())
        .map(|i| {
            let b = &found[i];
            !found
                .iter()
                .enumerate()
                .any(|(j, v)| j != i && v.w * v.h > 1.8 * b.w * b.h && v.contains(b.x, b.y))
        })
        .collect();
    Ok(found
        .into_iter()
        .zip(keep)
        .filter_map(|(b, k)| k.then_some(b))
        .collect())
}

// ---------------------------------------------------------------------------------------------
// Pembersihan (clean) berbasis patch ROI
// ---------------------------------------------------------------------------------------------

/// Potongan ROI `Straight RGBA8` hasil pembersihan (`rgba.len() == roi.w * roi.h * 4`).
#[derive(Debug, Clone, PartialEq, Eq)]
pub struct Patch {
    pub roi: RoiRect,
    pub rgba: Vec<u8>,
}

impl Patch {
    /// Tulis patch ke buffer halaman penuh (hanya piksel di dalam `roi`).
    pub fn apply_to(&self, page: &mut [u8], pw: u32, ph: u32) -> Result<(), EngineError> {
        validate_rgba_buffer(page.len(), pw, ph, None)?;
        if !self.roi.fits_within(pw, ph) {
            return Err(EngineError::RoiOutOfBounds);
        }
        let (rw, rh, ox, oy, fw) =
            (self.roi.w as usize, self.roi.h as usize, self.roi.x as usize, self.roi.y as usize, pw as usize);
        for ry in 0..rh {
            let d = ((oy + ry) * fw + ox) * 4;
            let s = ry * rw * 4;
            page[d..d + rw * 4].copy_from_slice(&self.rgba[s..s + rw * 4]);
        }
        Ok(())
    }
}

/// Baca ROI dari halaman + tumpukan patch sebelumnya (urutan = urutan penerapan).
pub fn read_region(page: &[u8], pw: usize, roi: RoiRect, overlay: &[Patch]) -> Vec<u8> {
    let (rw, rh, ox, oy) = (roi.w as usize, roi.h as usize, roi.x as usize, roi.y as usize);
    let mut out = vec![0u8; rw * rh * 4];
    for ry in 0..rh {
        let s = ((oy + ry) * pw + ox) * 4;
        out[ry * rw * 4..(ry + 1) * rw * 4].copy_from_slice(&page[s..s + rw * 4]);
    }
    for p in overlay {
        let ix0 = roi.x.max(p.roi.x);
        let iy0 = roi.y.max(p.roi.y);
        let ix1 = (roi.x + roi.w).min(p.roi.x + p.roi.w);
        let iy1 = (roi.y + roi.h).min(p.roi.y + p.roi.h);
        if ix0 >= ix1 || iy0 >= iy1 {
            continue;
        }
        let len = (ix1 - ix0) as usize * 4;
        for y in iy0..iy1 {
            let s = (((y - p.roi.y) as usize) * p.roi.w as usize + (ix0 - p.roi.x) as usize) * 4;
            let d = (((y - roi.y) as usize) * rw + (ix0 - roi.x) as usize) * 4;
            out[d..d + len].copy_from_slice(&p.rgba[s..s + len]);
        }
    }
    out
}

/// Satu ubin kerja `clean` (kotak bagian `box` yang mungkin sudah dibelah).
#[derive(Debug, Clone, Copy)]
struct PartBox {
    x: f64,
    y: f64,
    w: f64,
    h: f64,
}

fn leaf_roi(pb: PartBox, pw: usize, ph: usize) -> Option<RoiRect> {
    let x = (pb.x - pb.w * 0.56).floor().max(0.0);
    let y = (pb.y - pb.h * 0.56).floor().max(0.0);
    if x >= pw as f64 || y >= ph as f64 {
        return None;
    }
    let w = (pw as f64 - x).min((pb.w * 1.12).ceil());
    let h = (ph as f64 - y).min((pb.h * 1.12).ceil());
    if w < 1.0 || h < 1.0 {
        return None;
    }
    Some(RoiRect { x: x as u32, y: y as u32, w: w as u32, h: h as u32 })
}

fn split_parts(pb: PartBox, pw: usize, ph: usize, depth: u32, out: &mut Vec<PartBox>) -> Result<(), EngineError> {
    let Some(roi) = leaf_roi(pb, pw, ph) else {
        return Ok(());
    };
    let px = roi.pixel_count().ok_or(EngineError::InvalidDimensions)?;
    if px > CLEAN_TILE_PIXELS {
        if depth >= 8 {
            return Err(EngineError::RoiTooLarge);
        }
        let horizontal = roi.w >= roi.h;
        let len = if horizontal { pb.w } else { pb.h };
        for side in [-1.0_f64, 1.0] {
            let mut part = pb;
            if horizontal {
                part.x += len * 0.25 * side;
                part.w = len * 0.5;
            } else {
                part.y += len * 0.25 * side;
                part.h = len * 0.5;
            }
            split_parts(part, pw, ph, depth + 1, out)?;
        }
        return Ok(());
    }
    out.push(pb);
    Ok(())
}

struct LeafMasks {
    interior: Vec<u8>,
    /// `grown` (non-sistem) atau `solid` (sistem).
    ink: Vec<u8>,
    grown: Vec<u8>,
    ink_raw: Vec<u8>,
    grow: usize,
}

fn leaf_masks(rgba: &[u8], roi: RoiRect, b: &Balloon, pb: PartBox) -> LeafMasks {
    let (w, h) = (roi.w as usize, roi.h as usize);
    let n = w * h;
    let sys = b.kind == BubbleKind::System;
    let mut interior = vec![0u8; n];
    let mut ink = vec![0u8; n];
    let pad = (b.step * 1.3).ceil().max(2.0);
    for p in 0..n {
        let i = roi.x as f64 + (p % w) as f64;
        let j = roi.y as f64 + (p / w) as f64;
        if !b.contains(i, j)
            || !b.contains(i - pad, j)
            || !b.contains(i + pad, j)
            || !b.contains(i, j - pad)
            || !b.contains(i, j + pad)
        {
            continue;
        }
        if sys && ((i - b.x).abs() > b.w * 0.39 || (j - b.y).abs() > b.h * 0.4) {
            continue;
        }
        interior[p] = 1;
        let k = p * 4;
        let (r, g, bl) = (rgba[k] as f64, rgba[k + 1] as f64, rgba[k + 2] as f64);
        let lum = (r + 2.0 * g + bl) / 4.0;
        let is_ink = if sys {
            (lum < 66.0 && r.max(g).max(bl) < 106.0) || r.min(g).min(bl) > 210.0
        } else {
            lum < 166.0
        };
        if is_ink {
            ink[p] = 1;
        }
    }
    let grow = if sys {
        ((b.w * 0.015 + 0.5).floor() as usize).max(4)
    } else {
        ((pb.w.min(pb.h) * 0.006 + 0.5).floor() as usize).max(2)
    };
    let grown = extrema_u8(&ink, w, h, grow, true);
    let solid = if sys {
        let gap = ((b.w * 0.012 + 0.5).floor() as usize).max(2);
        let d = extrema_u8(&grown, w, h, gap, true);
        extrema_u8(&d, w, h, gap, false)
    } else {
        Vec::new()
    };
    let out = if sys { solid } else { grown.clone() };
    LeafMasks { interior, ink: out, grown, ink_raw: ink, grow }
}

/// Mask tinta (untuk `autoInk`) per ubin kerja; `bits` = hasil ekspansi (`grown`/`solid`).
#[derive(Debug, Clone, PartialEq, Eq)]
pub struct InkTile {
    pub roi: RoiRect,
    pub bits: Vec<u8>,
    pub interior: Vec<u8>,
}

/// Port `item.inkMask(emit)`: kembalikan mask tinta tiap ubin (kosong untuk panel sistem polos).
pub fn ink_tiles(page: &[u8], pw: u32, ph: u32, b: &Balloon) -> Result<Vec<InkTile>, EngineError> {
    ink_tiles_cancellable(page, pw, ph, b, None)
}

/// Varian [`ink_tiles`] dengan dukungan pembatalan kooperatif.
pub fn ink_tiles_cancellable(
    page: &[u8],
    pw: u32,
    ph: u32,
    b: &Balloon,
    cancel: Option<&AtomicBool>,
) -> Result<Vec<InkTile>, EngineError> {
    let (w, h) = check_page(page, pw, ph)?;
    if !b.is_cleanable() {
        return Ok(Vec::new());
    }
    let mut parts = Vec::new();
    split_parts(PartBox { x: b.x, y: b.y, w: b.w, h: b.h }, w, h, 0, &mut parts)?;
    let mut tiles = Vec::new();
    for pb in parts {
        crate::batch::check_cancel(cancel)?;
        let Some(roi) = leaf_roi(pb, w, h) else { continue };
        let rgba = read_region(page, w, roi, &[]);
        let m = leaf_masks(&rgba, roi, b, pb);
        tiles.push(InkTile { roi, bits: m.ink, interior: m.interior });
    }
    Ok(tiles)
}

/// Port `item.apply()` / `clean(ctx, box, contains, step)` → daftar patch ROI.
///
/// `overlay` = patch yang sudah diterapkan sebelumnya pada halaman (untuk pipeline batch yang
/// deterministik). Piksel di luar interior balon tidak pernah diubah.
pub fn clean_patches(
    page: &[u8],
    pw: u32,
    ph: u32,
    overlay: &[Patch],
    b: &Balloon,
) -> Result<Vec<Patch>, EngineError> {
    clean_patches_cancellable(page, pw, ph, overlay, b, None)
}

/// Varian [`clean_patches`] dengan dukungan pembatalan kooperatif.
pub fn clean_patches_cancellable(
    page: &[u8],
    pw: u32,
    ph: u32,
    overlay: &[Patch],
    b: &Balloon,
    cancel: Option<&AtomicBool>,
) -> Result<Vec<Patch>, EngineError> {
    let (w, h) = check_page(page, pw, ph)?;
    if !b.is_cleanable() {
        return Ok(Vec::new());
    }
    let mut parts = Vec::new();
    split_parts(PartBox { x: b.x, y: b.y, w: b.w, h: b.h }, w, h, 0, &mut parts)?;
    let sys = b.kind == BubbleKind::System;
    let mut produced: Vec<Patch> = Vec::new();
    for pb in parts {
        crate::batch::check_cancel(cancel)?;
        let Some(roi) = leaf_roi(pb, w, h) else { continue };
        let stack: Vec<Patch> = overlay.iter().chain(produced.iter()).cloned().collect();
        let mut rgba = read_region(page, w, roi, &stack);
        let m = leaf_masks(&rgba, roi, b, pb);
        let n = (roi.w * roi.h) as usize;
        if sys {
            let mut alpha = vec![0u8; n];
            for p in 0..n {
                if m.ink[p] != 0 && m.interior[p] != 0 {
                    alpha[p] = 255;
                }
            }
            let opts = RepairOptions {
                mode: RepairTargetMode::All,
                method: RepairMethod::Gradient,
                threshold: 0.0,
                spread: 0,
                seal: 5,
                reference_canvas_width: Some(pw),
                max_roi_pixels: MAX_REPAIR_ROI_PIXELS,
            };
            repair_roi_with_alpha_mask_cancellable(&mut rgba, &alpha, roi.w, roi.h, &opts, cancel)?;
        } else {
            let halo = extrema_u8(&m.ink_raw, roi.w as usize, roi.h as usize, m.grow + 10, true);
            let narration = b.kind == BubbleKind::Narration;
            for i in 0..n {
                if m.interior[i] == 0 {
                    continue;
                }
                let k = i * 4;
                let min = rgba[k].min(rgba[k + 1]).min(rgba[k + 2]);
                if m.grown[i] != 0 || (halo[i] != 0 && min > 210) || (narration && min >= 248) {
                    rgba[k] = 255;
                    rgba[k + 1] = 255;
                    rgba[k + 2] = 255;
                }
            }
        }
        produced.push(Patch { roi, rgba });
    }
    Ok(produced)
}

/// Terapkan `clean_patches` langsung ke halaman. Mengembalikan jumlah ubin yang ditulis.
pub fn clean_in_place(page: &mut [u8], pw: u32, ph: u32, b: &Balloon) -> Result<usize, EngineError> {
    let patches = clean_patches(page, pw, ph, &[], b)?;
    for p in &patches {
        p.apply_to(page, pw, ph)?;
    }
    Ok(patches.len())
}

// ---------------------------------------------------------------------------------------------
// Region (Balloons.find + fallback Cleaner.bubble) & area manual
// ---------------------------------------------------------------------------------------------

/// Hasil `region(x, y)` dari `editor.js`: balon hasil `Balloons` atau fallback `Cleaner.bubble`.
#[derive(Debug, Clone)]
pub enum Region {
    Balloon(Box<Balloon>),
    Plain(Box<DetectedBubble>),
}

/// Metadata seragam untuk UI/typeset.
#[derive(Debug, Clone, PartialEq)]
pub struct RegionMeta {
    pub kind: BubbleKind,
    pub shape: BubbleShape,
    pub x: f64,
    pub y: f64,
    pub w: f64,
    pub h: f64,
    pub color: [u8; 3],
    pub profile: Option<Vec<u8>>,
    pub outline: Option<Vec<[f64; 2]>>,
    pub cleanable: bool,
    pub fallback: bool,
}

impl Region {
    pub fn meta(&self) -> RegionMeta {
        match self {
            Region::Balloon(b) => RegionMeta {
                kind: b.kind,
                shape: b.shape,
                x: b.x,
                y: b.y,
                w: b.w,
                h: b.h,
                color: b.color,
                profile: b.profile.clone(),
                outline: b.outline.clone(),
                cleanable: b.is_cleanable(),
                fallback: false,
            },
            Region::Plain(d) => RegionMeta {
                kind: BubbleKind::Dialog,
                shape: BubbleShape::Oval,
                x: d.center_x,
                y: d.center_y,
                w: d.width as f64,
                h: d.height as f64,
                color: [d.paper_rgba[0], d.paper_rgba[1], d.paper_rgba[2]],
                profile: None,
                outline: None,
                cleanable: true,
                fallback: true,
            },
        }
    }

    pub fn contains(&self, x: f64, y: f64) -> bool {
        match self {
            Region::Balloon(b) => b.contains(x, y),
            Region::Plain(d) => d.contains(x, y),
        }
    }

    /// Patch pembersihan standar (`apply()`).
    pub fn clean_patches(
        &self,
        page: &[u8],
        pw: u32,
        ph: u32,
        overlay: &[Patch],
    ) -> Result<Vec<Patch>, EngineError> {
        match self {
            Region::Balloon(b) => clean_patches(page, pw, ph, overlay, b),
            Region::Plain(d) => {
                let (w, _) = check_page(page, pw, ph)?;
                let roi = d.roi;
                if !roi.fits_within(pw, ph) {
                    return Err(EngineError::RoiOutOfBounds);
                }
                let mut rgba = read_region(page, w, roi, overlay);
                for (i, &m) in d.ink_mask.iter().enumerate() {
                    if m != 0 {
                        rgba[i * 4..i * 4 + 4].copy_from_slice(&d.paper_rgba);
                    }
                }
                Ok(vec![Patch { roi, rgba }])
            }
        }
    }
}

/// Port `region(x, y)` (`editor.js`): `Balloons.find` lalu fallback `Cleaner.bubble`.
pub fn find_region(
    page: &[u8],
    pw: u32,
    ph: u32,
    x: f64,
    y: f64,
    tol: u8,
    seal: u32,
) -> Result<Option<Region>, EngineError> {
    find_region_cancellable(page, pw, ph, x, y, tol, seal, None)
}

/// Varian [`find_region`] dengan dukungan pembatalan kooperatif.
#[allow(clippy::too_many_arguments)]
pub fn find_region_cancellable(
    page: &[u8],
    pw: u32,
    ph: u32,
    x: f64,
    y: f64,
    tol: u8,
    seal: u32,
    cancel: Option<&AtomicBool>,
) -> Result<Option<Region>, EngineError> {
    if let Some(b) = find_cancellable(page, pw, ph, x, y, tol, cancel)? {
        return Ok(Some(Region::Balloon(Box::new(b))));
    }
    crate::batch::check_cancel(cancel)?;
    let opts = BubbleCleanOptions { tolerance: tol, seal };
    Ok(detect_bubble(page, pw, ph, x, y, opts)?.map(|d| Region::Plain(Box::new(d))))
}

/// Port `manualRegion(b).apply()`: hapus kotak manual (`x,y,w,h` integer, titik tengah) dengan
/// interpolasi gradien harmonik. Mengembalikan patch ROI (margin 16 px).
#[allow(clippy::too_many_arguments)]
pub fn manual_rect_patches(
    page: &[u8],
    pw: u32,
    ph: u32,
    overlay: &[Patch],
    cx: f64,
    cy: f64,
    bw: f64,
    bh: f64,
) -> Result<Vec<Patch>, EngineError> {
    manual_rect_patches_cancellable(page, pw, ph, overlay, cx, cy, bw, bh, None)
}

/// Varian [`manual_rect_patches`] dengan dukungan pembatalan kooperatif.
#[allow(clippy::too_many_arguments)]
pub fn manual_rect_patches_cancellable(
    page: &[u8],
    pw: u32,
    ph: u32,
    overlay: &[Patch],
    cx: f64,
    cy: f64,
    bw: f64,
    bh: f64,
    cancel: Option<&AtomicBool>,
) -> Result<Vec<Patch>, EngineError> {
    crate::batch::check_cancel(cancel)?;
    let (w, h) = check_page(page, pw, ph)?;
    if !(bw >= 1.0 && bh >= 1.0 && cx.is_finite() && cy.is_finite()) {
        return Err(EngineError::InvalidParameter);
    }
    let l = (cx - bw / 2.0).round().max(0.0);
    let t = (cy - bh / 2.0).round().max(0.0);
    let r = (l + bw.round()).min(w as f64);
    let bot = (t + bh.round()).min(h as f64);
    if r <= l || bot <= t {
        return Err(EngineError::RoiOutOfBounds);
    }
    let x = (l - 16.0).max(0.0);
    let y = (t - 16.0).max(0.0);
    let rw = (w as f64).min(r + 16.0) - x;
    let rh = (h as f64).min(bot + 16.0) - y;
    let roi = RoiRect { x: x as u32, y: y as u32, w: rw as u32, h: rh as u32 };
    let n = roi.pixel_count().ok_or(EngineError::InvalidDimensions)?;
    if n > MAX_REPAIR_ROI_PIXELS {
        return Err(EngineError::RoiTooLarge);
    }
    let mut rgba = read_region(page, w, roi, overlay);
    let mut alpha = vec![0u8; n];
    for j in t as u32..bot as u32 {
        for i in l as u32..r as u32 {
            alpha[((j - roi.y) * roi.w + i - roi.x) as usize] = 255;
        }
    }
    let opts = RepairOptions {
        mode: RepairTargetMode::All,
        method: RepairMethod::Gradient,
        threshold: 0.0,
        spread: 0,
        seal: 5,
        reference_canvas_width: Some(pw),
        max_roi_pixels: MAX_REPAIR_ROI_PIXELS,
    };
    repair_roi_with_alpha_mask_cancellable(&mut rgba, &alpha, roi.w, roi.h, &opts, cancel)?;
    Ok(vec![Patch { roi, rgba }])
}

/// Urutan baca (`multi.js` `finishBox`). Mengembalikan indeks terurut.
pub fn reading_order(items: &[(f64, f64, f64)], rtl: bool) -> Vec<usize> {
    crate::batch::reading_order(items, rtl)
}
