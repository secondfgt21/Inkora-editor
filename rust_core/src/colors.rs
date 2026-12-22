//! Utilitas matematika warna bebas-alokasi (port dari `colors.js`).
//!
//! Catatan arsitektur:
//! - UI Color Picker & kaca pembesar Pipet berada di Kotlin (Jetpack Compose).
//! - Modul ini menyediakan konversi warna dan perhitungan luminansi konsisten
//!   yang digunakan internal oleh `cleaner`, `bubbles`, dan `repair`.

/// Menghitung luminansi perseptual BT.601 (`0.299 R + 0.587 G + 0.114 B`)
/// selaras dengan `cleaner.js`.
#[inline]
pub fn luminance_bt601(r: u8, g: u8, b: u8) -> f32 {
    0.299 * (r as f32) + 0.587 * (g as f32) + 0.114 * (b as f32)
}

/// Menghitung luminansi cepat (`(R + 2*G + B) / 4`) selaras dengan `bubbles.js`.
#[inline]
pub fn luminance_fast(r: u8, g: u8, b: u8) -> u8 {
    (((r as u16) + 2 * (g as u16) + (b as u16)) >> 2) as u8
}
