//! Modul Smart Repair / Inpainting (`harmonic`, `textureFill`, `bridge`, `outlineMask`, `autoInk`).
//!
//! TODO Arsitektur Fase 2:
//! 1. Bekerja eksklusif pada potongan ROI (`margin = 100 px` di sekeliling mask sapuan,
//!    maksimal `1.900.000` piksel) dalam format `Straight RGBA8` + mask alpha.
//! 2. Kembalikan patch ROI hasil pemulihan beserta offset `(roi_x, roi_y)` dan jumlah piksel
//!    yang dipulihkan, sehingga Kotlin cukup menyimpan patch ROI *lossless* sebelum perubahan
//!    ke `cacheDir` untuk sistem Undo/Redo yang sangat hemat RAM dan ruang simpan.
//! 3. Port kasus uji `tests/cleaner.cjs` dan `tests/repair-v3.cjs` (`MAE < 1.5`, piksel di luar
//!    mask wajib 0 perubahan).

/// Placeholder Fase 1 untuk modul `repair`.
pub const MODULE_READY: bool = true;
