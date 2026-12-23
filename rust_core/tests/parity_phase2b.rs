//! Tes paritas Fase 2B: `effects.rs`, `bubbles.rs`, `batch.rs`, dan pembatalan `repair.rs`.
//!
//! Mengacu langsung pada `reference/Inkora-editor-main/tests/effects.cjs`,
//! `tests/multi-v3.cjs`, dan `tests/typeset-v4.cjs`.

#![allow(clippy::chunks_exact_to_as_chunks, clippy::too_many_arguments)]

use std::sync::atomic::{AtomicBool, Ordering};

use inkora_core::batch::{
    batch_clean_in_place, batch_clean_serial, batch_pool, reading_order, BatchTarget,
    MAX_BATCH_THREADS,
};
use inkora_core::bubbles::{
    clean_in_place, find, find_region, manual_rect_patches, scan, scan_cancellable, BubbleKind,
    ScanBox,
};
use inkora_core::effects::{
    column, inside, inverse, map, plan, square, valid, warp_premultiplied, Quad, WarpKind,
    WarpLayout,
};
use inkora_core::repair::{
    repair_roi_with_alpha_mask_cancellable, RepairMethod, RepairOptions, RepairTargetMode,
};
use inkora_core::EngineError;

// ---------------------------------------------------------------------------------------------
// Helper rasterisasi prosedural (tanpa pustaka canvas eksternal)
// ---------------------------------------------------------------------------------------------

struct Canvas {
    w: usize,
    h: usize,
    rgba: Vec<u8>,
}

impl Canvas {
    fn new(w: usize, h: usize, bg: [u8; 4]) -> Self {
        let mut rgba = vec![0u8; w * h * 4];
        for px in rgba.chunks_exact_mut(4) {
            px.copy_from_slice(&bg);
        }
        Self { w, h, rgba }
    }

    #[inline]
    fn set_px(&mut self, x: i32, y: i32, c: [u8; 4]) {
        if x < 0 || y < 0 || x >= self.w as i32 || y >= self.h as i32 {
            return;
        }
        let idx = (y as usize * self.w + x as usize) * 4;
        self.rgba[idx..idx + 4].copy_from_slice(&c);
    }

    #[inline]
    fn blend_px(&mut self, x: i32, y: i32, c: [u8; 4]) {
        if x < 0 || y < 0 || x >= self.w as i32 || y >= self.h as i32 {
            return;
        }
        let a = c[3] as f64 / 255.0;
        let idx = (y as usize * self.w + x as usize) * 4;
        for ch in 0..3 {
            let v = c[ch] as f64 * a + self.rgba[idx + ch] as f64 * (1.0 - a);
            self.rgba[idx + ch] = v.round().clamp(0.0, 255.0) as u8;
        }
        self.rgba[idx + 3] = 255;
    }

    fn fill_rect(&mut self, x: i32, y: i32, w: i32, h: i32, c: [u8; 4]) {
        let x0 = x.max(0);
        let y0 = y.max(0);
        let x1 = (x + w).min(self.w as i32);
        let y1 = (y + h).min(self.h as i32);
        for yy in y0..y1 {
            for xx in x0..x1 {
                self.set_px(xx, yy, c);
            }
        }
    }

    fn stroke_rect(&mut self, x: i32, y: i32, w: i32, h: i32, lw: i32, c: [u8; 4]) {
        let half = lw / 2;
        self.fill_rect(x - half, y - half, w + lw, lw, c);
        self.fill_rect(x - half, y + h - half, w + lw, lw, c);
        self.fill_rect(x - half, y - half, lw, h + lw, c);
        self.fill_rect(x + w - half, y - half, lw, h + lw, c);
    }

    fn fill_ellipse(&mut self, cx: f64, cy: f64, rx: f64, ry: f64, c: [u8; 4]) {
        let x0 = ((cx - rx).floor() as i32).max(0);
        let x1 = ((cx + rx).ceil() as i32).min(self.w as i32 - 1);
        let y0 = ((cy - ry).floor() as i32).max(0);
        let y1 = ((cy + ry).ceil() as i32).min(self.h as i32 - 1);
        for y in y0..=y1 {
            let dy = (y as f64 + 0.5 - cy) / ry;
            for x in x0..=x1 {
                let dx = (x as f64 + 0.5 - cx) / rx;
                if dx * dx + dy * dy <= 1.0 {
                    self.set_px(x, y, c);
                }
            }
        }
    }

    fn fill_polygon(&mut self, pts: &[[f64; 2]], c: [u8; 4]) {
        if pts.len() < 3 {
            return;
        }
        let min_y = pts.iter().map(|p| p[1]).fold(f64::INFINITY, f64::min).floor().max(0.0) as i32;
        let max_y = pts
            .iter()
            .map(|p| p[1])
            .fold(f64::NEG_INFINITY, f64::max)
            .ceil()
            .min(self.h as f64 - 1.0) as i32;
        let mut xs = Vec::new();
        for y in min_y..=max_y {
            let yf = y as f64 + 0.5;
            xs.clear();
            for i in 0..pts.len() {
                let a = pts[i];
                let b = pts[(i + 1) % pts.len()];
                if (a[1] <= yf && b[1] > yf) || (b[1] <= yf && a[1] > yf) {
                    let t = (yf - a[1]) / (b[1] - a[1]);
                    xs.push(a[0] + t * (b[0] - a[0]));
                }
            }
            xs.sort_by(|a, b| a.partial_cmp(b).unwrap_or(std::cmp::Ordering::Equal));
            for pair in xs.chunks_exact(2) {
                let x0 = (pair[0].floor() as i32).max(0);
                let x1 = (pair[1].ceil() as i32).min(self.w as i32 - 1);
                for x in x0..=x1 {
                    self.set_px(x, y, c);
                }
            }
        }
    }

    /// Simulasi barisan huruf (kotak-kotak kecil terpisah) seperti teks komik.
    fn draw_fake_text(&mut self, cx: i32, cy: i32, lines: usize, chars: usize, char_w: i32, char_h: i32, c: [u8; 4]) {
        let gap_x = (char_w / 3).max(2);
        let gap_y = (char_h / 2).max(4);
        let total_w = chars as i32 * (char_w + gap_x) - gap_x;
        let total_h = lines as i32 * (char_h + gap_y) - gap_y;
        let x0 = cx - total_w / 2;
        let y0 = cy - total_h / 2;
        for row in 0..lines {
            for col in 0..chars {
                let gx = x0 + col as i32 * (char_w + gap_x);
                let gy = y0 + row as i32 * (char_h + gap_y);
                self.fill_rect(gx, gy, char_w, char_h, c);
            }
        }
    }

    /// Skala bilinear sederhana untuk menguji resolusi `0.68` & `0.44` (`multi-v3.cjs`).
    fn resize(&self, nw: usize, nh: usize) -> Self {
        let mut out = vec![0u8; nw * nh * 4];
        for y in 0..nh {
            let sy = (y as f64 + 0.5) * self.h as f64 / nh as f64 - 0.5;
            let y0 = sy.floor().clamp(0.0, (self.h - 1) as f64) as usize;
            let y1 = (y0 + 1).min(self.h - 1);
            let fy = (sy - y0 as f64).clamp(0.0, 1.0);
            for x in 0..nw {
                let sx = (x as f64 + 0.5) * self.w as f64 / nw as f64 - 0.5;
                let x0 = sx.floor().clamp(0.0, (self.w - 1) as f64) as usize;
                let x1 = (x0 + 1).min(self.w - 1);
                let fx = (sx - x0 as f64).clamp(0.0, 1.0);
                let i00 = (y0 * self.w + x0) * 4;
                let i10 = (y0 * self.w + x1) * 4;
                let i01 = (y1 * self.w + x0) * 4;
                let i11 = (y1 * self.w + x1) * 4;
                let dst = (y * nw + x) * 4;
                for ch in 0..4 {
                    let top = self.rgba[i00 + ch] as f64 * (1.0 - fx) + self.rgba[i10 + ch] as f64 * fx;
                    let bot = self.rgba[i01 + ch] as f64 * (1.0 - fx) + self.rgba[i11 + ch] as f64 * fx;
                    out[dst + ch] = (top * (1.0 - fy) + bot * fy).round().clamp(0.0, 255.0) as u8;
                }
            }
        }
        Self { w: nw, h: nh, rgba: out }
    }

    fn sample_rect(&self, x: f64, y: f64, w: f64, h: f64) -> Vec<u8> {
        let x0 = (x.floor() as i32).clamp(0, self.w as i32) as usize;
        let y0 = (y.floor() as i32).clamp(0, self.h as i32) as usize;
        let rw = (w.floor() as usize).min(self.w - x0);
        let rh = (h.floor() as usize).min(self.h - y0);
        let mut out = Vec::with_capacity(rw * rh * 4);
        for ry in 0..rh {
            let start = ((y0 + ry) * self.w + x0) * 4;
            out.extend_from_slice(&self.rgba[start..start + rw * 4]);
        }
        out
    }
}

fn lerp_rgb(a: [u8; 3], b: [u8; 3], t: f64) -> [u8; 4] {
    let t = t.clamp(0.0, 1.0);
    [
        (a[0] as f64 + (b[0] as f64 - a[0] as f64) * t).round() as u8,
        (a[1] as f64 + (b[1] as f64 - a[1] as f64) * t).round() as u8,
        (a[2] as f64 + (b[2] as f64 - a[2] as f64) * t).round() as u8,
        255,
    ]
}

/// Port halaman latihan prosedural `demoMulti()` (1000×1380) dari `multi.js`.
fn build_demo_multi_page() -> Canvas {
    let mut c = Canvas::new(1000, 1380, [0, 0, 0, 255]);
    let outline = [0x19, 0x1c, 0x33, 255];
    let white = [255, 255, 255, 255];

    // Gradien latar diagonal (#fff1e5 -> #dedff9 @ 0.53 -> #252653 @ 1.0)
    let denom = 750.0_f64.powi(2) + 1380.0_f64.powi(2);
    for y in 0..1380 {
        for x in 0..1000 {
            let t = ((x as f64 * 750.0 + y as f64 * 1380.0) / denom).clamp(0.0, 1.0);
            let col = if t < 0.53 {
                lerp_rgb([0xff, 0xf1, 0xe5], [0xde, 0xdf, 0xf9], t / 0.53)
            } else {
                lerp_rgb([0xde, 0xdf, 0xf9], [0x25, 0x26, 0x53], (t - 0.53) / 0.47)
            };
            c.set_px(x, y, col);
        }
    }
    // Garis diagonal tipis semi-transparan
    for i in 0..26 {
        let x0 = (i * 46 - 180) as f64;
        let x1 = (i * 46 + 100) as f64;
        for y in 0..1380 {
            let xf = x0 + (x1 - x0) * (y as f64 / 1380.0);
            let xi = xf.round() as i32;
            c.blend_px(xi, y, [255, 255, 255, 133]);
            c.blend_px(xi + 1, y, [255, 255, 255, 133]);
        }
    }

    // 1) Dua kotak narasi menyatu (stroke 10px dulu, lalu isi putih agar batas gabung terbuka)
    c.stroke_rect(82, 74, 456, 182, 10, outline);
    c.stroke_rect(464, 213, 454, 167, 10, outline);
    c.fill_rect(82, 74, 456, 182, white);
    c.fill_rect(464, 213, 454, 167, white);
    c.draw_fake_text(310, 163, 2, 8, 12, 22, outline);
    c.draw_fake_text(691, 296, 1, 10, 12, 20, outline);

    // 2) Dua elips dialog menyatu (stroke + fill)
    c.fill_ellipse(349.0, 644.0, 196.0, 175.0, outline);
    c.fill_ellipse(645.0, 607.0, 182.0, 186.0, outline);
    c.fill_ellipse(349.0, 644.0, 191.0, 170.0, white);
    c.fill_ellipse(645.0, 607.0, 177.0, 181.0, white);
    c.draw_fake_text(330, 644, 2, 7, 14, 24, outline);
    c.draw_fake_text(660, 607, 2, 7, 14, 24, outline);

    // 3) Balon pikir bergerigi (148 duri + elips putih 154×197)
    for i in 0..148 {
        let t = i as f64 * std::f64::consts::PI / 74.0;
        let d = 1.19 + 0.055 * (i as f64 * 2.8).cos();
        let tri = [
            [260.0 + 153.0 * (t - 0.024).cos(), 1080.0 + 196.0 * (t - 0.024).sin()],
            [260.0 + 153.0 * d * t.cos(), 1080.0 + 196.0 * d * t.sin()],
            [260.0 + 153.0 * (t + 0.024).cos(), 1080.0 + 196.0 * (t + 0.024).sin()],
        ];
        c.fill_polygon(&tri, outline);
    }
    c.fill_ellipse(260.0, 1080.0, 154.0, 197.0, white);
    c.draw_fake_text(260, 1080, 2, 6, 14, 24, outline);

    // 4) Panel sistem biru-sian gradien vertikal + bingkai cyan + tulisan putih bertepi gelap
    for y in 942..(942 + 276) {
        let t = (y - 942) as f64 / 276.0;
        let col = if t < 0.57 {
            lerp_rgb([0x0f, 0x57, 0x99], [0x12, 0xa8, 0xcb], t / 0.57)
        } else {
            lerp_rgb([0x12, 0xa8, 0xcb], [0x95, 0xfa, 0xfa], (t - 0.57) / 0.43)
        };
        for x in 510..(510 + 430) {
            c.set_px(x, y, col);
        }
    }
    c.stroke_rect(510, 942, 430, 276, 6, [0x47, 0xe6, 0xf5, 255]);
    // Tulisan bertepi gelap + isi putih ('WISH SENT')
    c.draw_fake_text(725, 1080, 1, 8, 22, 34, outline);
    c.draw_fake_text(725, 1080, 1, 8, 14, 24, white);

    c
}

// ---------------------------------------------------------------------------------------------
// 1. Paritas effects.cjs (363 uji inversi homografi + konveksitas + Warp.column + premultiplied)
// ---------------------------------------------------------------------------------------------

#[test]
fn parity_effects_homography_363_checks_and_column() {
    let corners = [[0.0, 0.0], [1.0, 0.0], [1.0, 1.0], [0.0, 1.0]];
    let project = |m: &[f64; 9], p: [f64; 2]| -> [f64; 2] {
        let z = m[6] * p[0] + m[7] * p[1] + m[8];
        [(m[0] * p[0] + m[1] * p[1] + m[2]) / z, (m[3] * p[0] + m[4] * p[1] + m[5]) / z]
    };
    let quads: [Quad; 3] = [
        square(),
        [[-0.5, -0.27], [0.5, -0.65], [0.5, 0.65], [-0.5, 0.27]],
        [[-0.3, -0.5], [0.6, -0.4], [0.5, 0.7], [-0.65, 0.6]],
    ];
    let mut inverse_checks = 0usize;
    for q in &quads {
        assert!(valid(q));
        let fwd = map(q);
        let back = inverse(&fwd);
        for i in 0..4 {
            let p = project(&fwd, corners[i]);
            assert!((p[0] - q[i][0]).hypot(p[1] - q[i][1]) < 1e-7);
        }
        for y in 0..=10 {
            for x in 0..=10 {
                let p = [x as f64 / 10.0, y as f64 / 10.0];
                let rt = project(&back, project(&fwd, p));
                assert!((rt[0] - p[0]).hypot(rt[1] - p[1]) < 1e-7);
                inverse_checks += 1;
            }
        }
        assert!(inside(q, 0.0, 0.0));
        assert!(!inside(q, 3.0, 4.0));
    }
    assert_eq!(inverse_checks, 363);

    // Quad menyilang & degenerat wajib ditolak
    assert!(!valid(&[[0.0, 0.0], [1.0, 1.0], [1.0, 0.0], [0.0, 1.0]]));
    assert!(!valid(&[[0.0, 0.0], [1.0, 0.0], [1.0, 1.0], [0.0, 0.0]]));
    assert!(!valid(&[[-3.5, -0.5], [0.5, -0.5], [0.5, 0.5], [-0.5, 0.5]]));

    // Uji seluruh 7 deformasi Warp.column (terdefinisi dan stretch positif di rentang [-1..1])
    for kind in [
        WarpKind::None,
        WarpKind::Arc,
        WarpKind::Wave,
        WarpKind::Bulge,
        WarpKind::Flag,
        WarpKind::Rise,
        WarpKind::Fan,
        WarpKind::Pinch,
    ] {
        for &a in &[-0.8, 0.0, 0.8] {
            for &t in &[-1.0, -0.5, 0.0, 0.5, 1.0] {
                let [shift, stretch] = column(kind, t, a);
                assert!(shift.is_finite() && stretch.is_finite() && stretch > 0.1);
            }
        }
    }
}

#[test]
fn parity_effects_premultiplied_edges_do_not_darken() {
    // Teks/stroke putih-kuning cerah dengan gradasi alpha semi-transparan di atas latar transparan.
    // Kontrak Premultiplied RGBA8 menjamin tepi semi-transparan tetap cerah (tidak ber-halo hitam).
    let layout = WarpLayout {
        width: 140.0,
        content_height: 44.0,
        size: 28.0,
        stroke_size: 4.0,
        kind: WarpKind::Arc,
        bend: 60.0,
        quad: Some([[-0.5, -0.35], [0.5, -0.55], [0.5, 0.55], [-0.5, 0.35]]),
    };
    let p = plan(&layout).expect("plan warp valid");
    let sw = p.src_w as usize;
    let sh = p.src_h as usize;
    let mut src = vec![0u8; sw * sh * 4];

    // Gambar persegi panjang cerah (straight RGB = [255, 240, 180]) dengan tepi alpha gradasi 0..255
    let margin_x = sw / 5;
    let margin_y = sh / 4;
    for y in margin_y..(sh - margin_y) {
        for x in margin_x..(sw - margin_x) {
            let edge_dist = (x - margin_x)
                .min(sw - margin_x - 1 - x)
                .min(y - margin_y)
                .min(sh - margin_y - 1 - y);
            let a = ((edge_dist as f64 / 6.0).clamp(0.0, 1.0) * 255.0).round() as u8;
            let idx = (y * sw + x) * 4;
            // Premultiplied RGBA8: R,G,B = round(straight * a / 255)
            src[idx] = a; // 255 * a / 255
            src[idx + 1] = ((240 * a as u32 + 127) / 255) as u8;
            src[idx + 2] = ((180 * a as u32 + 127) / 255) as u8;
            src[idx + 3] = a;
        }
    }

    let out = warp_premultiplied(&src, &layout, &p).expect("warp premultiplied sukses");
    assert_eq!(out.pixels.len(), (out.out_w * out.out_h * 4) as usize);

    let mut semi_edges = 0usize;
    for px in out.pixels.chunks_exact(4) {
        let (r, g, b, a) = (px[0], px[1], px[2], px[3]);
        // Invarian premultiplied: kanal warna tidak pernah melampaui alpha
        assert!(r <= a && g <= a && b <= a, "premultiplied invariant violated: {px:?}");
        if (24..=230).contains(&a) {
            semi_edges += 1;
            let straight_r = r as f64 * 255.0 / a as f64;
            let straight_g = g as f64 * 255.0 / a as f64;
            let straight_b = b as f64 * 255.0 / a as f64;
            // Warna ter-unpremultiply harus tetap cerah (bukan gelap menuju 0)
            assert!(
                straight_r >= 240.0 && straight_g >= 220.0 && straight_b >= 165.0,
                "tepi semi-transparan menghitam: straight=({straight_r:.1},{straight_g:.1},{straight_b:.1}), raw={px:?}"
            );
        }
    }
    assert!(semi_edges > 50, "harus ada cukup piksel tepi semi-transparan untuk diuji");
}

// ---------------------------------------------------------------------------------------------
// 2. Paritas multi-v3.cjs (3 skala, 6 region, pembersihan independen, urutan baca ltr/rtl)
// ---------------------------------------------------------------------------------------------

#[test]
fn parity_multi_v3_three_scales_and_independent_cleanup() {
    let demo = build_demo_multi_page();
    for res in [1.0_f64, 0.68, 0.44] {
        let mut page = if (res - 1.0).abs() < 1e-9 {
            Canvas { w: demo.w, h: demo.h, rgba: demo.rgba.clone() }
        } else {
            demo.resize((demo.w as f64 * res) as usize, (demo.h as f64 * res) as usize)
        };
        let bx = ScanBox {
            x: page.w as f64 / 2.0,
            y: page.h as f64 / 2.0,
            w: page.w as f64,
            h: page.h as f64,
        };
        let found = scan(&page.rgba, page.w as u32, page.h as u32, bx, 32).expect("scan sukses");
        let mut kinds: Vec<&str> = found.iter().map(|b| b.kind.name()).collect();
        kinds.sort_unstable();
        assert_eq!(
            kinds,
            vec!["joined", "joined", "narration", "narration", "system", "thought"],
            "skala {res} gagal mendeteksi 6 region"
        );

        let joined: Vec<_> = found.iter().filter(|b| b.kind == BubbleKind::Joined).collect();
        assert_eq!(joined.len(), 2);
        let (first, other) = (joined[0], joined[1]);
        let before_first = page.sample_rect(
            first.x - first.w * 0.29,
            first.y - first.h * 0.26,
            first.w * 0.58,
            first.h * 0.52,
        );
        let before_other = page.sample_rect(
            other.x - other.w * 0.29,
            other.y - other.h * 0.26,
            other.w * 0.58,
            other.h * 0.52,
        );

        clean_in_place(&mut page.rgba, page.w as u32, page.h as u32, first).expect("clean first");
        let after_first = page.sample_rect(
            first.x - first.w * 0.29,
            first.y - first.h * 0.26,
            first.w * 0.58,
            first.h * 0.52,
        );
        let after_other = page.sample_rect(
            other.x - other.w * 0.29,
            other.y - other.h * 0.26,
            other.w * 0.58,
            other.h * 0.52,
        );
        assert_ne!(after_first, before_first, "balon pertama harus berubah setelah dibersihkan");
        assert_eq!(after_other, before_other, "balon saudara tidak boleh tersentuh");

        // Seluruh 6 region dapat ditemukan ulang via find() dan dibersihkan
        for region in &found {
            let hit = find(&page.rgba, page.w as u32, page.h as u32, region.x, region.y, 32)
                .expect("find sukses")
                .expect("region tetap terdeteksi");
            assert_eq!(hit.kind, region.kind);
            clean_in_place(&mut page.rgba, page.w as u32, page.h as u32, region).expect("clean ok");
        }
    }
}

#[test]
fn parity_reading_order_ltr_and_rtl() {
    // Dua baris balon: baris atas (0=kiri, 1=kanan, selisih y=20 < 0.42*100=42),
    // baris bawah (2=kiri, 3=kanan).
    let items = [
        (200.0, 100.0, 100.0), // 0: atas-kiri
        (600.0, 120.0, 100.0), // 1: atas-kanan
        (220.0, 350.0, 110.0), // 2: bawah-kiri
        (650.0, 340.0, 110.0), // 3: bawah-kanan
    ];
    assert_eq!(reading_order(&items, false), vec![0, 1, 2, 3]);
    assert_eq!(reading_order(&items, true), vec![1, 0, 3, 2]);
}

// ---------------------------------------------------------------------------------------------
// 3. Paritas typeset-v4.cjs (balon berekor panjang + pusat optik + profile[41] + outline)
// ---------------------------------------------------------------------------------------------

fn sample_quad(p0: [f64; 2], p1: [f64; 2], p2: [f64; 2], steps: usize, out: &mut Vec<[f64; 2]>) {
    for i in 1..=steps {
        let t = i as f64 / steps as f64;
        let mt = 1.0 - t;
        out.push([
            mt * mt * p0[0] + 2.0 * mt * t * p1[0] + t * t * p2[0],
            mt * mt * p0[1] + 2.0 * mt * t * p1[1] + t * t * p2[1],
        ]);
    }
}

fn sample_cubic(
    p0: [f64; 2],
    p1: [f64; 2],
    p2: [f64; 2],
    p3: [f64; 2],
    steps: usize,
    out: &mut Vec<[f64; 2]>,
) {
    for i in 1..=steps {
        let t = i as f64 / steps as f64;
        let mt = 1.0 - t;
        out.push([
            mt.powi(3) * p0[0] + 3.0 * mt * mt * t * p1[0] + 3.0 * mt * t * t * p2[0] + t.powi(3) * p3[0],
            mt.powi(3) * p0[1] + 3.0 * mt * mt * t * p1[1] + 3.0 * mt * t * t * p2[1] + t.powi(3) * p3[1],
        ]);
    }
}

#[test]
fn parity_typeset_v4_irregular_long_tail_balloon() {
    let mut c = Canvas::new(650, 500, [0x12, 0x13, 0x21, 255]);
    let mut poly = vec![[67.0, 100.0]];
    sample_quad([67.0, 100.0], [208.0, 135.0], [414.0, 45.0], 24, &mut poly);
    sample_cubic([414.0, 45.0], [393.0, 127.0], [484.0, 72.0], [559.0, 58.0], 24, &mut poly);
    sample_quad([559.0, 58.0], [494.0, 200.0], [543.0, 321.0], 24, &mut poly);
    sample_quad([543.0, 321.0], [501.0, 298.0], [501.0, 333.0], 12, &mut poly);
    poly.push([363.0, 345.0]);
    poly.push([289.0, 478.0]);
    poly.push([338.0, 350.0]);
    sample_quad([338.0, 350.0], [220.0, 338.0], [124.0, 362.0], 24, &mut poly);
    sample_quad([124.0, 362.0], [173.0, 238.0], [67.0, 100.0], 24, &mut poly);
    c.fill_polygon(&poly, [255, 255, 255, 255]);

    let found = find(&c.rgba, 650, 500, 265.0, 210.0, 32)
        .expect("find sukses")
        .expect("balon ekor panjang harus terdeteksi");
    assert_eq!(found.kind, BubbleKind::Dialog);
    assert!(
        (found.x - 329.0).abs() < 12.0 && (found.y - 216.0).abs() < 12.0,
        "pusat optik melenceng: ({}, {})",
        found.x,
        found.y
    );
    assert_eq!(found.profile.as_ref().map(Vec::len), Some(41));
    assert!(found.outline.as_ref().is_some_and(|o| o.len() >= 8));
    assert!(found.contains(455.0, 210.0));
}

// ---------------------------------------------------------------------------------------------
// 4. Panel sistem biru-sian dibersihkan dengan gradien harmonik (bukan putih polos)
// ---------------------------------------------------------------------------------------------

#[test]
fn system_panel_uses_harmonic_gradient_not_flat_white() {
    let mut page = build_demo_multi_page();
    let sys = find(&page.rgba, page.w as u32, page.h as u32, 725.0, 1080.0, 32)
        .expect("find sukses")
        .expect("panel sistem harus terdeteksi");
    assert_eq!(sys.kind, BubbleKind::System);
    assert!(sys.inscribed);
    assert_eq!(sys.color, [36, 157, 198]);

    clean_in_place(&mut page.rgba, page.w as u32, page.h as u32, &sys).expect("clean system ok");

    // Area tengah teks ('WISH SENT' di sekitar 725, 1080) harus kembali ke warna biru-sian,
    // bukan putih polos [255, 255, 255].
    let mut cyan_pixels = 0usize;
    let mut white_pixels = 0usize;
    for y in 1068..1092 {
        for x in 650..800 {
            let idx = (y * page.w + x) * 4;
            let (r, g, b) = (page.rgba[idx], page.rgba[idx + 1], page.rgba[idx + 2]);
            if r > 240 && g > 240 && b > 240 {
                white_pixels += 1;
            }
            if b as i32 - r as i32 > 30 && g as i32 - r as i32 > 20 {
                cyan_pixels += 1;
            }
        }
    }
    assert_eq!(white_pixels, 0, "panel sistem tidak boleh dicat putih polos");
    assert!(cyan_pixels > 3000, "area teks panel sistem harus pulih ke gradien biru-sian");
}

// ---------------------------------------------------------------------------------------------
// 5. Balon besar menyentuh tepi jendela awal (aturan ROI anti-terpotong)
// ---------------------------------------------------------------------------------------------

#[test]
fn large_balloon_straddling_initial_window_edge_is_not_rejected() {
    // Halaman strip webtoon 600×2600 (base_step = 1, tinggi jendela awal = 1800 px).
    // Balon raksasa berada di y = 1400..2100 sehingga menyentuh tepi jendela y = 1800.
    let mut page = Canvas::new(600, 2600, [30, 34, 48, 255]);
    page.fill_ellipse(300.0, 1750.0, 220.0, 340.0, [20, 20, 30, 255]);
    page.fill_ellipse(300.0, 1750.0, 210.0, 330.0, [255, 255, 255, 255]);
    page.draw_fake_text(300, 1750, 3, 6, 14, 24, [20, 20, 30, 255]);

    let found = find(&page.rgba, 600, 2600, 300.0, 1750.0, 32)
        .expect("find sukses")
        .expect("balon besar melintasi tepi jendela tidak boleh ditolak");
    assert!((found.x - 300.0).abs() < 20.0);
    assert!((found.y - 1750.0).abs() < 25.0);
    assert!(found.h > 500.0, "tinggi balon harus dipetakan ke koordinat halaman penuh");

    let scanned = scan(
        &page.rgba,
        600,
        2600,
        ScanBox { x: 300.0, y: 1300.0, w: 600.0, h: 2600.0 },
        32,
    )
    .expect("scan strip panjang sukses");
    assert!(
        scanned.iter().any(|b| (b.y - 1750.0).abs() < 30.0),
        "scan() harus menemukan balon besar yang melintasi batas jendela 1800px"
    );
}

// ---------------------------------------------------------------------------------------------
// 6. Batch deterministik (paralel pool terbatas == serial byte-per-byte) & CancelToken
// ---------------------------------------------------------------------------------------------

#[test]
fn batch_parallel_matches_serial_byte_for_byte_including_overlapping_rois() {
    assert_eq!(batch_pool().current_num_threads(), MAX_BATCH_THREADS);
    assert!((2..=4).contains(&MAX_BATCH_THREADS));

    let demo = build_demo_multi_page();
    let bx = ScanBox {
        x: demo.w as f64 / 2.0,
        y: demo.h as f64 / 2.0,
        w: demo.w as f64,
        h: demo.h as f64,
    };
    let found = scan(&demo.rgba, demo.w as u32, demo.h as u32, bx, 32).expect("scan sukses");
    assert_eq!(found.len(), 6);

    // Gabungkan 6 balon (termasuk 2 pasangan menyatu yang ROI-nya bertumpuk) + 1 kotak manual
    // yang sengaja bertumpuk dengan tepi kotak narasi pertama.
    let mut targets: Vec<BatchTarget> = found
        .into_iter()
        .map(|b| BatchTarget::Balloon(Box::new(b)))
        .collect();
    targets.push(BatchTarget::ManualRect {
        x: 490.0,
        y: 220.0,
        w: 60.0,
        h: 40.0,
    });

    let mut serial_buf = demo.rgba.clone();
    let mut parallel_buf = demo.rgba.clone();

    let s_sum = batch_clean_serial(&mut serial_buf, demo.w as u32, demo.h as u32, &targets, None)
        .expect("serial sukses");
    let p_sum = batch_clean_in_place(&mut parallel_buf, demo.w as u32, demo.h as u32, &targets, None)
        .expect("parallel sukses");

    assert_eq!(p_sum, s_sum);
    assert_eq!(p_sum.cleaned_count, 7);
    assert!(p_sum.dirty_roi.is_some());
    assert_eq!(
        parallel_buf, serial_buf,
        "hasil batch paralel wajib identik byte-per-byte dengan eksekusi serial"
    );
    assert_ne!(parallel_buf, demo.rgba);
}

#[test]
fn cancellation_aborts_cleanly_without_partial_mutation() {
    let demo = build_demo_multi_page();
    let cancel = AtomicBool::new(true);

    // 1) scan_cancellable
    let scan_res = scan_cancellable(
        &demo.rgba,
        demo.w as u32,
        demo.h as u32,
        ScanBox { x: 500.0, y: 690.0, w: 1000.0, h: 1380.0 },
        32,
        Some(&cancel),
    );
    assert_eq!(scan_res.unwrap_err(), EngineError::Cancelled);

    // 2) batch_clean_in_place tidak memutasi halaman saat dibatalkan
    let mut page_copy = demo.rgba.clone();
    let targets = vec![BatchTarget::ManualRect {
        x: 300.0,
        y: 160.0,
        w: 80.0,
        h: 40.0,
    }];
    let batch_res = batch_clean_in_place(
        &mut page_copy,
        demo.w as u32,
        demo.h as u32,
        &targets,
        Some(&cancel),
    );
    assert_eq!(batch_res.unwrap_err(), EngineError::Cancelled);
    assert_eq!(page_copy, demo.rgba, "buffer tidak boleh dimutasi saat batch dibatalkan");

    // 3) repair_roi_with_alpha_mask_cancellable
    let mut roi = vec![120u8; 32 * 32 * 4];
    let roi_orig = roi.clone();
    let mask = vec![255u8; 32 * 32];
    let opts = RepairOptions {
        mode: RepairTargetMode::All,
        method: RepairMethod::Gradient,
        ..RepairOptions::default()
    };
    let rep_res = repair_roi_with_alpha_mask_cancellable(&mut roi, &mask, 32, 32, &opts, Some(&cancel));
    assert_eq!(rep_res.unwrap_err(), EngineError::Cancelled);
    assert_eq!(roi, roi_orig);
    assert!(cancel.load(Ordering::Relaxed));
}

// ---------------------------------------------------------------------------------------------
// 7. Keamanan batas input, overflow, dan fallback find_region
// ---------------------------------------------------------------------------------------------

#[test]
fn safety_limits_and_region_fallback() {
    // Quad tidak valid -> InvalidParameter
    let bad_layout = WarpLayout {
        width: 100.0,
        content_height: 40.0,
        size: 20.0,
        stroke_size: 0.0,
        kind: WarpKind::None,
        bend: 0.0,
        quad: Some([[0.0, 0.0], [1.0, 1.0], [1.0, 0.0], [0.0, 1.0]]),
    };
    assert_eq!(plan(&bad_layout).unwrap_err(), EngineError::InvalidParameter);

    // Buffer mismatch
    assert_eq!(
        find(&[0u8; 16], 10, 10, 5.0, 5.0, 32).unwrap_err(),
        EngineError::BufferLengthMismatch
    );

    // Manual rect di luar batas
    let tiny = vec![255u8; 20 * 20 * 4];
    assert_eq!(
        manual_rect_patches(&tiny, 20, 20, &[], 500.0, 500.0, 10.0, 10.0).unwrap_err(),
        EngineError::RoiOutOfBounds
    );

    // find_region pada balon kecil gelap (luminance < 88 -> prefers_light_text)
    let mut dark_page = Canvas::new(220, 220, [240, 240, 240, 255]);
    dark_page.fill_ellipse(110.0, 110.0, 70.0, 55.0, [255, 255, 255, 255]);
    dark_page.fill_ellipse(110.0, 110.0, 62.0, 47.0, [30, 34, 46, 255]);
    dark_page.draw_fake_text(110, 110, 1, 4, 8, 14, [240, 240, 240, 255]);

    let reg = find_region(&dark_page.rgba, 220, 220, 80.0, 110.0, 34, 0)
        .expect("find_region sukses")
        .expect("fallback Cleaner.bubble harus menangkap balon gelap");
    let meta = reg.meta();
    assert!(meta.fallback);
    let lum = meta.color[0] as f64 * 0.3 + meta.color[1] as f64 * 0.59 + meta.color[2] as f64 * 0.11;
    assert!(lum < 88.0, "balon gelap harus melaporkan warna latar luminance < 88 (lum={lum})");
}
