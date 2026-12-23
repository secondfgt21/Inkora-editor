//! Uji paritas Fase 2A terhadap `reference/Inkora-editor-main/tests/cleaner.cjs`,
//! `tests/repair-v3.cjs`, helper `autoInk` (`repair-ui.js`), keamanan batas ROI,
//! dan benchmark kecepatan 18-percobaan ala `tests/benchmark.cjs`.

use std::time::Instant;

use inkora_core::cleaner::{
    clean_bubble_in_place, detect_bubble, detect_bubble_in_roi, BubbleCleanOptions, RoiRect,
    MAX_CLEANER_ROI_PIXELS,
};
use inkora_core::colors::f64_to_u8_clamped;
use inkora_core::repair::{
    repair_roi_rgba_in_place, repair_subrect_in_full_image, smart_repair_bubble_in_place,
    RepairMethod, RepairOptions, RepairTargetMode, MAX_REPAIR_ROI_PIXELS,
};
use inkora_core::EngineError;

const W_CLEANER: u32 = 280;
const H_CLEANER: u32 = 210;

fn make_gray_canvas(w: u32, h: u32, mut f: impl FnMut(i32, i32) -> u8) -> Vec<u8> {
    let mut d = vec![0u8; (w * h * 4) as usize];
    for y in 0..h as i32 {
        for x in 0..w as i32 {
            let v = f(x, y);
            let k = ((y as u32 * w + x as u32) * 4) as usize;
            d[k] = v;
            d[k + 1] = v;
            d[k + 2] = v;
            d[k + 3] = 255;
        }
    }
    d
}

fn make_rgba_canvas(w: u32, h: u32, mut f: impl FnMut(i32, i32) -> [u8; 4]) -> Vec<u8> {
    let mut d = vec![0u8; (w * h * 4) as usize];
    for y in 0..h as i32 {
        for x in 0..w as i32 {
            let rgba = f(x, y);
            let k = ((y as u32 * w + x as u32) * 4) as usize;
            d[k..k + 4].copy_from_slice(&rgba);
        }
    }
    d
}

#[inline]
fn pixel_r(buf: &[u8], w: u32, x: u32, y: u32) -> u8 {
    buf[((y * w + x) * 4) as usize]
}

#[inline]
fn ellipse_dist(x: i32, y: i32) -> f64 {
    (((x - 140) as f64) / 98.0).hypot(((y - 105) as f64) / 75.0)
}

/// Paritas `tests/cleaner.cjs` baris 11–17:
/// Deteksi pusat balon + penghapusan huruf 'O' tertutup pada 3 kombinasi warna kertas & tinta,
/// serta jaminan 0 perubahan piksel di luar `ink_mask`.
#[test]
fn parity_cleaner_bubble_centre_and_enclosed_o() {
    for (paper, ink) in [(255u8, 0u8), (217u8, 30u8), (18u8, 255u8)] {
        let mut img = make_gray_canvas(W_CLEANER, H_CLEANER, |x, y| {
            let d = ellipse_dist(x, y);
            if d > 1.05 {
                100
            } else if d > 1.0 {
                ink
            } else {
                let ring = (((x - 140) as f64).hypot((y - 105) as f64) - 6.0).abs();
                if ring < 2.0 {
                    ink
                } else {
                    paper
                }
            }
        });
        let before = img.clone();

        let found = detect_bubble(
            &img,
            W_CLEANER,
            H_CLEANER,
            140.0,
            105.0,
            BubbleCleanOptions::default(),
        )
        .expect("detect_bubble should not error")
        .expect("closed bubble must be detected");

        assert!((found.center_x - 140.0).abs() < 1.0, "cx={}", found.center_x);
        assert!((found.center_y - 105.0).abs() < 1.0, "cy={}", found.center_y);
        assert_eq!(found.hole_pixels, 193, "hole pixel count parity with JS");
        assert_eq!(pixel_r(&img, W_CLEANER, 146, 105), ink);

        let dirty_roi = found
            .apply_to_full_rgba(&mut img, W_CLEANER, H_CLEANER)
            .expect("apply should succeed");
        assert_eq!(dirty_roi, found.roi);
        assert!(dirty_roi.x > 0 && dirty_roi.y > 0);

        // Huruf 'O' terhapus menjadi warna kertas, sedangkan garis balon & latar luar utuh.
        assert_eq!(pixel_r(&img, W_CLEANER, 146, 105), paper);
        assert_eq!(pixel_r(&img, W_CLEANER, 240, 105), ink);
        assert_eq!(pixel_r(&img, W_CLEANER, 255, 105), 100);

        // Verifikasi ketat: 0 byte berubah di luar `found.ink_mask`!
        for y in 0..H_CLEANER {
            for x in 0..W_CLEANER {
                let in_mask = if dirty_roi.contains_point(x as i32, y as i32) {
                    let rx = (x - dirty_roi.x) as usize;
                    let ry = (y - dirty_roi.y) as usize;
                    found.ink_mask[ry * (dirty_roi.w as usize) + rx] != 0
                } else {
                    false
                };
                let idx = ((y * W_CLEANER + x) * 4) as usize;
                if !in_mask {
                    assert_eq!(
                        &img[idx..idx + 4],
                        &before[idx..idx + 4],
                        "pixel ({x},{y}) outside ink_mask was modified!"
                    );
                }
            }
        }
    }
}

/// Paritas `tests/cleaner.cjs` baris 18–20 + verifikasi opsi `seal` pada garis balon bercelah tipis.
#[test]
fn parity_cleaner_open_area_rejected_and_seal_closes_small_gap() {
    // Kanvas putih polos wajib ditolak.
    let blank = make_gray_canvas(W_CLEANER, H_CLEANER, |_, _| 255);
    assert_eq!(
        detect_bubble(
            &blank,
            W_CLEANER,
            H_CLEANER,
            40.0,
            80.0,
            BubbleCleanOptions::default()
        ),
        Ok(None)
    );

    // Balon terbuka lebar di sisi kiri (`x <= 58` tanpa garis) wajib ditolak (`cleaner.cjs` baris 19).
    let wide_open = make_gray_canvas(W_CLEANER, H_CLEANER, |x, y| {
        let d = ellipse_dist(x, y);
        if d > 1.0 && d < 1.05 && x > 58 {
            0
        } else {
            255
        }
    });
    assert_eq!(
        detect_bubble(
            &wide_open,
            W_CLEANER,
            H_CLEANER,
            140.0,
            105.0,
            BubbleCleanOptions::default()
        ),
        Ok(None)
    );

    // Balon dengan celah kecil 2 piksel pada garis tepi kanan (`y in 104..=105`):
    // - `seal = 0` bocor dan menolak balon (`None`),
    // - `seal = 2` menutup celah, mendeteksi balon, dan membersihkan huruf 'O' di tengahnya.
    let mut gapped = make_gray_canvas(W_CLEANER, H_CLEANER, |x, y| {
        let d = ellipse_dist(x, y);
        let is_gap = x > 220 && (y == 104 || y == 105);
        let is_outline = d > 1.0 && d < 1.06 && !is_gap;
        let is_letter_o = (((x - 140) as f64).hypot((y - 105) as f64) - 6.0).abs() < 2.0;
        if is_outline || is_letter_o {
            0
        } else {
            255
        }
    });

    assert_eq!(
        detect_bubble(
            &gapped,
            W_CLEANER,
            H_CLEANER,
            140.0,
            105.0,
            BubbleCleanOptions {
                tolerance: 34,
                seal: 0
            }
        ),
        Ok(None)
    );

    let sealed = clean_bubble_in_place(
        &mut gapped,
        W_CLEANER,
        H_CLEANER,
        140.0,
        105.0,
        BubbleCleanOptions {
            tolerance: 34,
            seal: 2,
        },
    )
    .expect("sealed clean should succeed")
    .expect("sealed bubble should be detected");

    assert!((sealed.center_x - 140.0).abs() < 2.0);
    assert_eq!(pixel_r(&gapped, W_CLEANER, 146, 105), 255);
}

/// Paritas `tests/cleaner.cjs` baris 21–29: mode `all`, `dark`, dan `light`.
#[test]
fn parity_repair_modes_all_dark_light() {
    for mode in [
        RepairTargetMode::All,
        RepairTargetMode::Dark,
        RepairTargetMode::Light,
    ] {
        let ink = if mode == RepairTargetMode::Light {
            255u8
        } else {
            0u8
        };
        let mut p = make_gray_canvas(W_CLEANER, H_CLEANER, |x, y| {
            if (130..136).contains(&x) && (90..=115).contains(&y) {
                ink
            } else {
                (80 + x / 3 + y / 4) as u8
            }
        });
        let m = make_rgba_canvas(W_CLEANER, H_CLEANER, |x, y| {
            let active = if mode == RepairTargetMode::All {
                (130..136).contains(&x) && (90..=115).contains(&y)
            } else {
                x > 100 && x < 170 && y > 70 && y < 130
            };
            [128, 0, 0, if active { 255 } else { 0 }]
        });

        let opts = RepairOptions {
            mode,
            method: RepairMethod::Auto,
            threshold: 25.0,
            spread: 1,
            seal: 5,
            reference_canvas_width: None,
            max_roi_pixels: MAX_REPAIR_ROI_PIXELS,
        };

        let count = repair_roi_rgba_in_place(&mut p, &m, W_CLEANER, H_CLEANER, &opts)
            .expect("repair should succeed");
        assert_eq!(count, 224, "mode={mode:?} pixel count parity with JS");
        let restored = pixel_r(&p, W_CLEANER, 134, 103) as i32;
        assert!((restored - 149).abs() < 6, "mode={mode:?} restored={restored}");
        assert_eq!(pixel_r(&p, W_CLEANER, 90, 110), 137);
    }
}

/// Paritas `tests/cleaner.cjs` baris 30–40: mode `outline` (putih) dan `outlineBlack` (hitam).
#[test]
fn parity_repair_modes_outline_white_and_black() {
    for mode in [RepairTargetMode::OutlineWhite, RepairTargetMode::OutlineBlack] {
        let bg = 120u8;
        let line = if mode == RepairTargetMode::OutlineWhite {
            255u8
        } else {
            0u8
        };
        let mut p = make_gray_canvas(W_CLEANER, H_CLEANER, |x, y| {
            let r = (x - 140).abs().max((y - 105).abs());
            if r < 10 {
                255 - line
            } else if r < 15 {
                line
            } else {
                bg
            }
        });
        let before = p.clone();
        let m = make_rgba_canvas(W_CLEANER, H_CLEANER, |x, y| {
            let inside = (x - 140).abs() < 25 && (y - 105).abs() < 25;
            [0, 0, 0, if inside { 255 } else { 0 }]
        });

        let opts = RepairOptions {
            mode,
            method: RepairMethod::Auto,
            threshold: 30.0,
            spread: 2,
            seal: 4,
            reference_canvas_width: None,
            max_roi_pixels: MAX_REPAIR_ROI_PIXELS,
        };

        let size = repair_roi_rgba_in_place(&mut p, &m, W_CLEANER, H_CLEANER, &opts)
            .expect("outline repair should succeed");
        assert_eq!(size, 1089, "mode={mode:?} exact 33x33 interior+outline parity");
        assert_eq!(pixel_r(&p, W_CLEANER, 140, 105), bg);
        assert_eq!(pixel_r(&p, W_CLEANER, 152, 105), bg);

        // Piksel di luar kotak seleksi + spread wajib 0 perubahan
        for y in 0..H_CLEANER as i32 {
            for x in 0..W_CLEANER as i32 {
                if (x - 140).abs() >= 27 || (y - 105).abs() >= 27 {
                    let k = ((y as u32 * W_CLEANER + x as u32) * 4) as usize;
                    assert_eq!(&p[k..k + 4], &before[k..k + 4]);
                }
            }
        }
    }
}

fn dot_screen(x: i32, y: i32) -> u8 {
    // Selaras 1:1 dengan `dotScreen(x, y)` di `tests/cleaner.cjs` baris 41–44.
    let shift = (3.0 * ((y as f64) / 18.0).sin() + 0.5).floor() as i32;
    let dx = ((x + shift) % 12) - 6;
    let dy = (y % 12) - 6;
    let dot = if dx * dx + dy * dy < 5 { 106.0 } else { 0.0 };
    (158.0 + (x as f64) / 10.0 + (y as f64) / 8.0 - dot).floor() as u8
}

/// Paritas `tests/cleaner.cjs` baris 41–62: raster titik melengkung (`curved dots`)
/// & jaminan 0 perubahan di luar lingkaran seleksi.
#[test]
fn parity_repair_curved_dots_screentone_and_outside_unchanged() {
    let run_trial = |method: RepairMethod| -> f64 {
        let mut p = make_gray_canvas(W_CLEANER, H_CLEANER, dot_screen);
        let original = p.clone();
        let m = make_rgba_canvas(W_CLEANER, H_CLEANER, |x, y| {
            let inside = ((x - 140) as f64).hypot((y - 105) as f64) < 24.0;
            [0, 0, 0, if inside { 255 } else { 0 }]
        });

        let mut points = Vec::new();
        for y in 0..H_CLEANER as i32 {
            for x in 0..W_CLEANER as i32 {
                if ((x - 140) as f64).hypot((y - 105) as f64) < 24.0 {
                    let k = ((y as u32 * W_CLEANER + x as u32) * 4) as usize;
                    p[k] = 255;
                    p[k + 1] = 255;
                    p[k + 2] = 255;
                    points.push((x, y));
                }
            }
        }

        let opts = RepairOptions {
            mode: RepairTargetMode::All,
            method,
            threshold: 42.0,
            spread: 0,
            seal: 5,
            reference_canvas_width: None,
            max_roi_pixels: MAX_REPAIR_ROI_PIXELS,
        };
        repair_roi_rgba_in_place(&mut p, &m, W_CLEANER, H_CLEANER, &opts)
            .expect("dotScreen repair should succeed");

        // Seluruh piksel di luar lingkaran radius 24 wajib 0 byte berubah!
        for y in 0..H_CLEANER as i32 {
            for x in 0..W_CLEANER as i32 {
                if ((x - 140) as f64).hypot((y - 105) as f64) >= 24.0 {
                    let k = ((y as u32 * W_CLEANER + x as u32) * 4) as usize;
                    assert_eq!(&p[k..k + 4], &original[k..k + 4]);
                }
            }
        }

        let total_abs: f64 = points
            .iter()
            .map(|&(x, y)| {
                let actual = pixel_r(&p, W_CLEANER, x as u32, y as u32) as f64;
                let expected = dot_screen(x, y) as f64;
                (actual - expected).abs()
            })
            .sum();
        total_abs / (points.len() as f64)
    };

    let baseline_mae = run_trial(RepairMethod::Gradient); // setara 'smooth'
    let repaired_mae = run_trial(RepairMethod::Auto);
    println!(
        "[parity cleaner.cjs] curved dots MAE: gradient/smooth = {baseline_mae:.2}, auto = {repaired_mae:.2}"
    );
    assert!(repaired_mae < baseline_mae);
    assert!(repaired_mae < 1.0, "expected sub-1.0 MAE on curved dots, got {repaired_mae}");
}

/// Paritas `tests/repair-v3.cjs` baris 1–30:
/// Verifikasi `MAE < 1.5` pada `slope` (gradasi miring), `line` (garis miring),
/// dan `screen` (pola titik 11x11), serta 0 perubahan pada kanal Alpha & luar mask.
#[test]
fn parity_repair_v3_slope_line_screen_mae_under_1_5() {
    const W: u32 = 252;
    const H: u32 = 199;
    const N: usize = (W * H) as usize;

    let trial = |method: RepairMethod, signal: fn(i32, i32) -> u8| -> f64 {
        let mut d = vec![0u8; N * 4];
        let mut clean = vec![0u8; N * 4];
        let mut alpha = vec![0u8; N * 4];

        for p in 0..N {
            let x = (p % W as usize) as i32;
            let y = (p / W as usize) as i32;
            let v = signal(x, y);
            let hole = (71..=181).contains(&x) && (64..=134).contains(&y);

            clean[4 * p..4 * p + 4].copy_from_slice(&[v, v, v, 255]);
            if hole {
                d[4 * p..4 * p + 4].copy_from_slice(&[251, 34, 11, 255]);
                alpha[4 * p + 3] = 255;
            } else {
                d[4 * p..4 * p + 4].copy_from_slice(&[v, v, v, 255]);
            }
        }

        let opts = RepairOptions {
            mode: RepairTargetMode::All,
            method,
            threshold: 24.0,
            spread: 0,
            seal: 5,
            reference_canvas_width: None,
            max_roi_pixels: MAX_REPAIR_ROI_PIXELS,
        };
        let count = repair_roi_rgba_in_place(&mut d, &alpha, W, H, &opts)
            .expect("repair-v3 trial should succeed");
        assert_eq!(count, 111 * 71);

        let mut err = 0.0_f64;
        for i in 0..N {
            for c in 0..4 {
                let delta = d[i * 4 + c].abs_diff(clean[i * 4 + c]);
                if c == 3 || alpha[i * 4 + 3] == 0 {
                    assert_eq!(delta, 0, "pixel {i} ch {c} outside mask or alpha changed!");
                } else {
                    err += delta as f64;
                }
            }
        }
        err / ((count * 3) as f64)
    };

    let slope_fn: fn(i32, i32) -> u8 =
        |x, y| f64_to_u8_clamped(20.0 + (x as f64) * 0.2 + (y as f64) * 0.8);
    let line_fn: fn(i32, i32) -> u8 = |x, y| {
        if (3 * y - x - 170).abs() < 7 {
            18
        } else {
            238
        }
    };
    let screen_fn: fn(i32, i32) -> u8 = |x, y| {
        let dx = (x % 11) - 5;
        let dy = (y % 11) - 5;
        if dx * dx + dy * dy < 6 {
            60
        } else {
            212
        }
    };

    for (name, manual_method, sig) in [
        ("slope", RepairMethod::Gradient, slope_fn),
        ("line", RepairMethod::Line, line_fn),
        ("screen", RepairMethod::Line, screen_fn),
    ] {
        let mae_auto = trial(RepairMethod::Auto, sig);
        let mae_manual = trial(manual_method, sig);
        println!(
            "[parity repair-v3.cjs] {name} MAE auto / manual = {mae_auto:.3} / {mae_manual:.3}"
        );
        assert!(mae_auto < 1.5, "{name} auto MAE {mae_auto} >= 1.5");
        assert!(mae_manual < 1.5, "{name} manual MAE {mae_manual} >= 1.5");
    }
}

/// Verifikasi alur `detect_bubble` -> `auto_ink` -> `smart_repair_bubble_in_place`
/// beserta pengembalian offset ROI dan perlindungan piksel di luar mask huruf.
#[test]
fn parity_auto_ink_smart_bubble_repair_preserves_non_masked_pixels() {
    // Balon dengan latar gradasi halus (toleransi 34 mencakup gradasi lembut di dalam balon)
    // dan cincin tinta hitam huruf 'O' di tengah.
    let mut img = make_gray_canvas(W_CLEANER, H_CLEANER, |x, y| {
        let d = ellipse_dist(x, y);
        if d > 1.06 {
            95
        } else if d > 1.0 {
            15
        } else if (((x - 140) as f64).hypot((y - 105) as f64) - 6.0).abs() < 2.0 {
            10
        } else {
            (225 + (y - 105) / 5).clamp(205, 245) as u8
        }
    });
    let before = img.clone();

    let bubble = detect_bubble(
        &img,
        W_CLEANER,
        H_CLEANER,
        140.0,
        105.0,
        BubbleCleanOptions::default(),
    )
    .expect("detect ok")
    .expect("bubble detected");

    let res = smart_repair_bubble_in_place(
        &mut img,
        W_CLEANER,
        H_CLEANER,
        &bubble,
        RepairMethod::Gradient,
    )
    .expect("smart repair ok")
    .expect("non-empty ink mask");

    assert_eq!(res.repaired_pixels, bubble.mask_pixels);
    // Huruf 'O' di (146, 105) telah dipulihkan ke warna gradasi kertas (~225), bukan hitam (10).
    let healed = pixel_r(&img, W_CLEANER, 146, 105);
    assert!(healed > 210, "expected healed paper > 210, got {healed}");

    // Seluruh piksel di luar `bubble.ink_mask` wajib 0 perubahan!
    for y in 0..H_CLEANER {
        for x in 0..W_CLEANER {
            let in_ink = if bubble.roi.contains_point(x as i32, y as i32) {
                let rx = (x - bubble.roi.x) as usize;
                let ry = (y - bubble.roi.y) as usize;
                bubble.ink_mask[ry * (bubble.roi.w as usize) + rx] != 0
            } else {
                false
            };
            if !in_ink {
                let k = ((y * W_CLEANER + x) * 4) as usize;
                assert_eq!(&img[k..k + 4], &before[k..k + 4]);
            }
        }
    }
}

/// Tes batas input, overflow dimensi, dan batas maksimum piksel ROI.
#[test]
fn safety_dimension_overflow_and_roi_pixel_limits() {
    let mut small = vec![255u8; 16 * 4];
    let small_mask = vec![0u8; 16 * 4];

    // Dimensi 0
    assert_eq!(
        detect_bubble(&[], 0, 100, 0.0, 0.0, BubbleCleanOptions::default()),
        Err(EngineError::InvalidDimensions)
    );
    assert_eq!(
        repair_roi_rgba_in_place(&mut [], &[], 10, 0, &RepairOptions::default()),
        Err(EngineError::InvalidDimensions)
    );

    // Panjang buffer salah
    assert_eq!(
        repair_roi_rgba_in_place(&mut small[..60], &small_mask, 4, 4, &RepairOptions::default()),
        Err(EngineError::BufferLengthMismatch)
    );

    // Overflow perkalian `u32::MAX * u32::MAX`
    assert_eq!(
        detect_bubble(&small, u32::MAX, u32::MAX, 1.0, 1.0, BubbleCleanOptions::default()),
        Err(EngineError::InvalidDimensions)
    );

    // Melampaui MAX_CLEANER_ROI_PIXELS (4,000,000 piksel): 2001 x 2000 = 4,002,000
    let oversize_w = (MAX_CLEANER_ROI_PIXELS / 2000 + 1) as u32;
    assert_eq!(
        detect_bubble_in_roi(
            &[],
            oversize_w,
            2000,
            0,
            0,
            2500,
            2500,
            100.0,
            100.0,
            BubbleCleanOptions::default()
        ),
        Err(EngineError::RoiTooLarge)
    );

    // Melampaui batas piksel ROI pada `repair`
    let strict_opts = RepairOptions {
        max_roi_pixels: 10,
        ..RepairOptions::default()
    };
    assert_eq!(
        repair_roi_rgba_in_place(&mut small, &small_mask, 4, 4, &strict_opts),
        Err(EngineError::RoiTooLarge)
    );

    // ROI keluar batas halaman pada `repair_subrect_in_full_image`
    assert_eq!(
        repair_subrect_in_full_image(
            &mut small,
            &small_mask,
            4,
            4,
            RoiRect {
                x: 2,
                y: 2,
                w: 3,
                h: 2
            },
            &RepairOptions::default()
        ),
        Err(EngineError::RoiOutOfBounds)
    );
}

/// Benchmark 18-percobaan (6 potongan ROI x 3 bentuk mask `disk`, `box`, `strokes`)
/// pada halaman komik sintetis `674 x 1536` mengikuti struktur `tests/benchmark.cjs`.
#[test]
fn benchmark_18_trials_synthetic_comic_page() {
    const SRC_W: u32 = 674;
    const SRC_H: u32 = 1536;

    // Bangun halaman komik sintetis 674 x 1536 dengan campuran gradasi panel, garis miring, dan screentone.
    let src = make_rgba_canvas(SRC_W, SRC_H, |x, y| {
        if y < 680 {
            // Panel gradasi warna + titik screentone halus
            let dot = if ((x + 2) % 10 - 5).pow(2) + ((y + 2) % 10 - 5).pow(2) < 5 {
                48
            } else {
                0
            };
            let r = (210 - y / 9 - dot).clamp(20, 245) as u8;
            let g = (220 - x / 12 - dot).clamp(25, 248) as u8;
            let b = (242 - dot / 2).clamp(40, 252) as u8;
            [r, g, b, 255]
        } else {
            // Panel garis kecepatan diagonal + gradasi latar
            let stripe = if ((2 * y - x) % 19).abs() < 4 { 62 } else { 0 };
            let base = (195 + (x / 16) - (y - 680) / 14 - stripe).clamp(24, 245) as u8;
            [base, base.saturating_add(8), base.saturating_add(18), 255]
        }
    });

    // Koordinat 6 crop identik `tests/benchmark.cjs` baris 8–9.
    let crops: [(u32, u32, u32, u32, f64, f64); 6] = [
        (420, 597, 212, 275, 100.0, 140.0),
        (140, 755, 206, 133, 100.0, 77.0),
        (381, 709, 270, 182, 103.0, 100.0),
        (92, 595, 155, 303, 55.0, 221.0),
        (444, 590, 203, 280, 143.0, 135.0),
        (194, 719, 251, 173, 134.0, 119.0),
    ];

    type MaskFn = fn(f64, f64) -> bool;
    let masks: [MaskFn; 3] = [
        |x, y| x * x + y * y <= 24.0 * 24.0,
        |x, y| x.abs() <= 28.8 && y.abs() <= 19.2,
        |x, y| {
            x.abs() < 24.0
                && y.abs() < 24.0
                && ((x - y).abs() < 5.0 || (y + 13.0).abs() < 4.0 || (x - 13.0).abs() < 4.0)
        },
    ];

    for method in [
        RepairMethod::Gradient,
        RepairMethod::Auto,
        RepairMethod::Texture,
    ] {
        let t0 = Instant::now();
        let mut mae_sum = 0.0_f64;
        let mut psnr_sum = 0.0_f64;
        let mut trials = 0usize;

        for &(left, top, w, h, cx, cy) in &crops {
            for &mask_fn in &masks {
                let n = (w * h) as usize;
                let mut clean_crop = vec![0u8; n * 4];
                for row in 0..h {
                    let s = (((top + row) * SRC_W + left) * 4) as usize;
                    let d = ((row * w) * 4) as usize;
                    clean_crop[d..d + (w as usize) * 4]
                        .copy_from_slice(&src[s..s + (w as usize) * 4]);
                }

                let mut damaged = clean_crop.clone();
                let mut mask_rgba = vec![0u8; n * 4];
                for p in 0..n {
                    let px = (p % w as usize) as f64 - cx;
                    let py = (p / w as usize) as f64 - cy;
                    if mask_fn(px, py) {
                        mask_rgba[p * 4 + 3] = 255;
                        damaged[p * 4] = 255;
                        damaged[p * 4 + 1] = 255;
                        damaged[p * 4 + 2] = 255;
                    }
                }

                let opts = RepairOptions {
                    mode: RepairTargetMode::All,
                    method,
                    threshold: 42.0,
                    spread: 0,
                    seal: 5,
                    reference_canvas_width: Some(w),
                    max_roi_pixels: MAX_REPAIR_ROI_PIXELS,
                };

                let repaired_n =
                    repair_roi_rgba_in_place(&mut damaged, &mask_rgba, w, h, &opts)
                        .expect("benchmark repair should succeed");
                assert!(repaired_n > 0);

                let mut err = 0.0_f64;
                let mut sq = 0.0_f64;
                for i in 0..damaged.len() {
                    if i % 4 != 3 && mask_rgba[i - (i % 4) + 3] != 0 {
                        let diff = (damaged[i] as f64) - (clean_crop[i] as f64);
                        err += diff.abs();
                        sq += diff * diff;
                    }
                }

                let mae = err / ((repaired_n * 3) as f64);
                let psnr = if sq == 0.0 {
                    99.0
                } else {
                    10.0 * (255.0_f64 * 255.0 * ((repaired_n * 3) as f64) / sq).log10()
                };
                mae_sum += mae;
                psnr_sum += psnr;
                trials += 1;
            }
        }

        let elapsed_ms = t0.elapsed().as_secs_f64() * 1000.0;
        println!(
            "[benchmark 18 trials] {method:?}: mean MAE = {:.2}, mean PSNR = {:.2} dB, total time = {:.2} ms ({:.2} ms/trial)",
            mae_sum / (trials as f64),
            psnr_sum / (trials as f64),
            elapsed_ms,
            elapsed_ms / (trials as f64)
        );
    }
}
