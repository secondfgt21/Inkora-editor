//! Utilitas matematika warna bebas-alokasi (port dari `colors.js` baris 2–13).
//!
//! Menyediakan:
//! - Palet 14 warna bawaan Inkora (`PALETTE_HEX` & `PALETTE_RGB`)
//! - Konversi `to_hex`, `to_hex_bytes`, `to_rgb`, `hsv`, `rgb_to_hsv`, `hsv_to_rgb_f64`, `hsv_hex`
//! - Helper cepat tanpa alokasi untuk loop piksel internal `cleaner`, `repair`, dan `bubbles`:
//!   luminansi BT.601 (`luminance_bt601`), luminansi cepat (`luminance_fast`), jarak warna Chebyshev
//!   (`chebyshev_distance`), kuantisasi bin 12-bit (`quantize_rgb444`), dan pembulatan
//!   `Uint8ClampedArray` (`f32_to_u8_clamped` / `f64_to_u8_clamped`).

/// 14 warna palet bawaan Inkora V5 (`colors.js` baris 2).
pub const PALETTE_HEX: [&str; 14] = [
    "#ffffff", "#e1e6ef", "#a1acbf", "#606b80", "#363e51", "#161820", "#000000",
    "#f13858", "#ff793f", "#ffd54b", "#18bd84", "#3b86ff", "#824ae9", "#f35ab4",
];

/// Representasi RGB `[u8; 3]` dari 14 warna palet bawaan Inkora V5.
pub const PALETTE_RGB: [[u8; 3]; 14] = [
    [0xff, 0xff, 0xff],
    [0xe1, 0xe6, 0xef],
    [0xa1, 0xac, 0xbf],
    [0x60, 0x6b, 0x80],
    [0x36, 0x3e, 0x51],
    [0x16, 0x18, 0x20],
    [0x00, 0x00, 0x00],
    [0xf1, 0x38, 0x58],
    [0xff, 0x79, 0x3f],
    [0xff, 0xd5, 0x4b],
    [0x18, 0xbd, 0x84],
    [0x3b, 0x86, 0xff],
    [0x82, 0x4a, 0xe9],
    [0xf3, 0x5a, 0xb4],
];

const HEX_LOWER: &[u8; 16] = b"0123456789abcdef";

/// Konversi `[R, G, B]` ke array ASCII `#rrggbb` 7-byte di stack (0 alokasi heap).
#[inline]
pub const fn to_hex_bytes(rgb: [u8; 3]) -> [u8; 7] {
    [
        b'#',
        HEX_LOWER[(rgb[0] >> 4) as usize],
        HEX_LOWER[(rgb[0] & 0x0F) as usize],
        HEX_LOWER[(rgb[1] >> 4) as usize],
        HEX_LOWER[(rgb[1] & 0x0F) as usize],
        HEX_LOWER[(rgb[2] >> 4) as usize],
        HEX_LOWER[(rgb[2] & 0x0F) as usize],
    ]
}

/// Port dari `toHex(rgb)` di `colors.js`: menghasilkan string `#rrggbb` huruf kecil.
#[inline]
pub fn to_hex(rgb: [u8; 3]) -> String {
    let bytes = to_hex_bytes(rgb);
    // Seluruh byte dijamin ASCII valid.
    String::from_utf8_lossy(&bytes).into_owned()
}

/// Port `toHex` untuk input float `[f64; 3]` mengikuti pembulatan `Math.round(x)` JavaScript
/// (`floor(x + 0.5)` yang di-clamp ke `0..=255`).
#[inline]
pub fn to_hex_f64(rgb: [f64; 3]) -> String {
    to_hex(round_rgb_js(rgb))
}

#[inline]
fn round_channel_js(x: f64) -> u8 {
    if !x.is_finite() {
        return 0;
    }
    (x + 0.5).floor().clamp(0.0, 255.0) as u8
}

#[inline]
pub fn round_rgb_js(rgb: [f64; 3]) -> [u8; 3] {
    [
        round_channel_js(rgb[0]),
        round_channel_js(rgb[1]),
        round_channel_js(rgb[2]),
    ]
}

#[inline]
const fn decode_hex_nibble(b: u8) -> Option<u8> {
    match b {
        b'0'..=b'9' => Some(b - b'0'),
        b'a'..=b'f' => Some(b - b'a' + 10),
        b'A'..=b'F' => Some(b - b'A' + 10),
        _ => None,
    }
}

/// Port aman dari `toRgb(hex)` di `colors.js` (mendukung `#rrggbb`, `rrggbb`, `#rgb`, dan `rgb`
/// sesuai validasi input HEX di `colors.js` baris 90–93, tanpa alokasi heap).
pub fn to_rgb(hex: &str) -> Option<[u8; 3]> {
    let trimmed = hex.trim().as_bytes();
    let raw = if trimmed.first() == Some(&b'#') {
        &trimmed[1..]
    } else {
        trimmed
    };

    match raw.len() {
        6 => {
            let r = (decode_hex_nibble(raw[0])? << 4) | decode_hex_nibble(raw[1])?;
            let g = (decode_hex_nibble(raw[2])? << 4) | decode_hex_nibble(raw[3])?;
            let b = (decode_hex_nibble(raw[4])? << 4) | decode_hex_nibble(raw[5])?;
            Some([r, g, b])
        }
        3 => {
            let r = decode_hex_nibble(raw[0])?;
            let g = decode_hex_nibble(raw[1])?;
            let b = decode_hex_nibble(raw[2])?;
            Some([(r << 4) | r, (g << 4) | g, (b << 4) | b])
        }
        _ => None,
    }
}

/// Konversi `[R, G, B]` ke `(H, S, V)` dengan `H in [0, 360)`, `S in [0, 1]`, `V in [0, 1]`.
/// Selaras 1:1 dengan `hsv(hex)` di `colors.js` baris 6–10.
pub fn rgb_to_hsv(rgb: [u8; 3]) -> (f64, f64, f64) {
    let r = (rgb[0] as f64) / 255.0;
    let g = (rgb[1] as f64) / 255.0;
    let b = (rgb[2] as f64) / 255.0;
    let v = r.max(g).max(b);
    let min_c = r.min(g).min(b);
    let d = v - min_c;

    let h_raw = if d == 0.0 {
        0.0
    } else if v == r {
        (g - b) / d
    } else if v == g {
        2.0 + (b - r) / d
    } else {
        4.0 + (r - g) / d
    };

    let h = (h_raw * 60.0 + 360.0).rem_euclid(360.0);
    let s = if v != 0.0 { d / v } else { 0.0 };
    (h, s, v)
}

/// Port langsung dari `hsv(hex)` di `colors.js`.
#[inline]
pub fn hsv(hex: &str) -> Option<(f64, f64, f64)> {
    to_rgb(hex).map(rgb_to_hsv)
}

/// Menghitung kanal `[R, G, B]` float (`0.0..=255.0`) dari `(h, s, v)` sesuai rumus
/// `colors.js` baris 12: `[5, 3, 1].map(i => { let k = (i + h/60) % 6; return 255*v*(1 - s*max(0, min(1, k, 4-k))) })`.
#[inline]
pub fn hsv_to_rgb_f64(h: f64, s: f64, v: f64) -> [f64; 3] {
    let s_clamped = s.clamp(0.0, 1.0);
    let v_clamped = v.clamp(0.0, 1.0);
    [5.0, 3.0, 1.0].map(|i| {
        let k = (i + h / 60.0).rem_euclid(6.0);
        let m = 1.0_f64.min(k).min(4.0 - k).max(0.0);
        255.0 * v_clamped * (1.0 - s_clamped * m)
    })
}

/// Konversi `(h, s, v)` langsung ke `[u8; 3]` tanpa alokasi string.
#[inline]
pub fn hsv_to_rgb(h: f64, s: f64, v: f64) -> [u8; 3] {
    round_rgb_js(hsv_to_rgb_f64(h, s, v))
}

/// Port langsung dari `hsvHex(h, s, v)` di `colors.js` baris 11–13.
#[inline]
pub fn hsv_hex(h: f64, s: f64, v: f64) -> String {
    to_hex(hsv_to_rgb(h, s, v))
}

/// Menghitung luminansi perseptual BT.601 (`0.299 R + 0.587 G + 0.114 B`),
/// selaras dengan `light[i]` di `cleaner.js`.
#[inline]
pub fn luminance_bt601(r: u8, g: u8, b: u8) -> f32 {
    0.299 * (r as f32) + 0.587 * (g as f32) + 0.114 * (b as f32)
}

/// Menghitung luminansi cepat (`(R + 2*G + B) / 4`), selaras dengan `bubbles.js`
/// dan `editor.js` (`useBubble`).
#[inline]
pub const fn luminance_fast(r: u8, g: u8, b: u8) -> u8 {
    (((r as u16) + 2 * (g as u16) + (b as u16)) >> 2) as u8
}

/// Jarak warna maksimum per-kanal (`L_infinity` / Chebyshev):
/// `max(|r1 - r2|, |g1 - g2|, |b1 - b2|)`.
/// Dipakai di flood-fill `cleaner.js` baris 34.
#[inline]
pub const fn chebyshev_distance(a: [u8; 3], b: [u8; 3]) -> u8 {
    let dr = a[0].abs_diff(b[0]);
    let dg = a[1].abs_diff(b[1]);
    let db = a[2].abs_diff(b[2]);
    let m = if dr > dg { dr } else { dg };
    if m > db { m } else { db }
}

/// Indeks bin histogram warna 12-bit (`0..4096`) selaras dengan `cleaner.js` baris 17:
/// `(r >> 4) * 256 + (g >> 4) * 16 + (b >> 4)`.
#[inline]
pub const fn quantize_rgb444(r: u8, g: u8, b: u8) -> usize {
    ((r as usize >> 4) << 8) | ((g as usize >> 4) << 4) | (b as usize >> 4)
}

/// Konversi `f32` ke `u8` mengikuti semantik `Uint8ClampedArray` pada HTML5 Canvas JavaScript
/// (clamp ke `[0, 255]` + round-half-to-even).
#[inline]
pub fn f32_to_u8_clamped(v: f32) -> u8 {
    if v.is_nan() {
        0
    } else {
        v.clamp(0.0, 255.0).round_ties_even() as u8
    }
}

/// Konversi `f64` ke `u8` mengikuti semantik `Uint8ClampedArray` pada HTML5 Canvas JavaScript
/// (clamp ke `[0, 255]` + round-half-to-even).
#[inline]
pub fn f64_to_u8_clamped(v: f64) -> u8 {
    if v.is_nan() {
        0
    } else {
        v.clamp(0.0, 255.0).round_ties_even() as u8
    }
}

#[cfg(test)]
mod tests {
    use super::*;

    #[test]
    fn test_palette_roundtrip_hex_rgb_hsv() {
        for (idx, &hex) in PALETTE_HEX.iter().enumerate() {
            let parsed = to_rgb(hex).expect("valid palette hex");
            assert_eq!(parsed, PALETTE_RGB[idx]);
            assert_eq!(to_hex(parsed), hex);

            let (h, s, v) = hsv(hex).expect("valid hsv");
            assert!((0.0..360.0).contains(&h));
            assert!((0.0..=1.0).contains(&s));
            assert!((0.0..=1.0).contains(&v));

            let rebuilt = hsv_hex(h, s, v);
            let rebuilt_rgb = to_rgb(&rebuilt).expect("rebuilt hex valid");
            // Selisih pembulatan round-trip HSV maks <= 1 level
            assert!(chebyshev_distance(parsed, rebuilt_rgb) <= 1, "{hex} -> {rebuilt}");
        }
    }

    #[test]
    fn test_short_and_uppercase_hex_parsing() {
        assert_eq!(to_rgb("#fff"), Some([255, 255, 255]));
        assert_eq!(to_rgb("0f8"), Some([0x00, 0xff, 0x88]));
        assert_eq!(to_rgb("#305FF1"), Some([0x30, 0x5f, 0xf1]));
        assert_eq!(to_rgb("#12345"), None);
        assert_eq!(to_rgb("#zzzzzz"), None);
    }

    #[test]
    fn test_hsv_known_primaries_and_grays() {
        assert_eq!(hsv("#000000"), Some((0.0, 0.0, 0.0)));
        assert_eq!(hsv("#ffffff"), Some((0.0, 0.0, 1.0)));
        assert_eq!(hsv("#ff0000"), Some((0.0, 1.0, 1.0)));
        assert_eq!(hsv("#00ff00"), Some((120.0, 1.0, 1.0)));
        assert_eq!(hsv("#0000ff"), Some((240.0, 1.0, 1.0)));
        assert_eq!(hsv_hex(0.0, 1.0, 1.0), "#ff0000");
        assert_eq!(hsv_hex(120.0, 1.0, 1.0), "#00ff00");
        assert_eq!(hsv_hex(240.0, 1.0, 1.0), "#0000ff");
    }

    #[test]
    fn test_uint8_clamped_rounding_ties_even() {
        assert_eq!(f32_to_u8_clamped(-12.5), 0);
        assert_eq!(f32_to_u8_clamped(300.0), 255);
        assert_eq!(f32_to_u8_clamped(f32::NAN), 0);
        assert_eq!(f32_to_u8_clamped(2.5), 2); // ties to even
        assert_eq!(f32_to_u8_clamped(3.5), 4); // ties to even
    }

    #[test]
    fn test_luminance_and_quantize_helpers() {
        assert!((luminance_bt601(255, 255, 255) - 255.0).abs() < 0.01);
        assert_eq!(luminance_fast(255, 255, 255), 255);
        assert_eq!(luminance_fast(0, 0, 0), 0);
        assert_eq!(quantize_rgb444(0xF3, 0x5A, 0xB4), 0xF5B);
    }
}
