//! Modul pembersihan balon standar & morfologi piksel (port dari `cleaner.js`).
//!
//! TODO Arsitektur Fase 2:
//! 1. Aturan ROI Crop: Operasi lokal (`bubble` double flood-fill) bekerja pada potongan ROI
//!    dengan pengembalian offset `(roi_x, roi_y)` relatif terhadap gambar sumber penuh.
//!    Jika flood-fill menyentuh tepi ROI sebelum mencapai batas maksimum halaman, ROI wajib
//!    diperluas otomatis agar balon besar atau `system panel` tidak terpotong (`leak` palsu).
//! 2. Kontrak Buffer Piksel: Menerima buffer `Straight RGBA8` (`4 * width * height` byte).
//! 3. Morfologi `extrema` (sliding-window max/min `O(W*H)`) dibagikan ke `bubbles` dan `repair`.

/// Placeholder Fase 1 untuk modul `cleaner`.
pub const MODULE_READY: bool = true;
