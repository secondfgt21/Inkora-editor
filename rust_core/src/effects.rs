//! Modul efek lengkung huruf (`Warp`) & proyeksi perspektif 4 titik (`effects.js`).
//!
//! TODO Arsitektur Fase 2:
//! 1. Kontrak Buffer Piksel (`Straight RGBA8` vs `Premultiplied RGBA8`):
//!    - `android.graphics.Bitmap` (`ARGB_8888`) menyimpan piksel dalam format *premultiplied alpha*
//!      secara default di memori native, sedangkan formula bilinear di `effects.js` melakukan
//!      pembobotan premultiplied dari input *straight RGBA* (`A * data[r] / alpha`).
//!    - Dokumentasikan dan tegakkan kontrak eksplisit (`AlphaFormat::Straight` vs
//!      `AlphaFormat::Premultiplied`) di API `warp_rgba`, lengkap dengan unit test khusus
//!      pada *stroke* dan gradasi teks semi-transparan agar tidak muncul halo/tepi gelap.
//! 2. Port 363 kasus uji inversi homografi & konveksitas quad dari `tests/effects.cjs`.

/// Placeholder Fase 1 untuk modul `effects`.
pub const MODULE_READY: bool = true;
