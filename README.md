# Inkora Mobile

Aplikasi Android native **Inkora** (editor pembersih balon & *typesetting* webtoon/komik) dengan arsitektur hybrid **Kotlin (Jetpack Compose Material 3) + Rust (`cargo-ndk` & JNI)**.

> Snapshot aplikasi web asli **Inkora V5** tersimpan utuh pada branch/tag `web-v5-ref` serta di folder referensi read-only `reference/Inkora-editor-main/` (tidak dimasukkan ke dalam APK).

---

## Struktur Proyek

```text
.
├── reference/Inkora-editor-main/   # Referensi kode web asli Inkora V5 (read-only, di luar APK)
├── notices/                        # Lisensi SIL OFL 7 font lokal & Lucide ISC
├── rust_core/                      # Crate inti Rust: cdylib (.so Android) + rlib (cargo test Linux)
│   ├── .cargo/config.toml          # Linker flag 16 KB page alignment (-Wl,-z,max-page-size=16384)
│   ├── Cargo.toml
│   └── src/
│       ├── lib.rs                  # Ekspor JNI aman (std::panic::catch_unwind)
│       ├── cleaner.rs              # Pembersih balon & morfologi piksel
│       ├── bubbles.rs              # Deteksi siluet, pemisahan balon menyatu, & profil 41-chord
│       ├── effects.rs              # Warp 8 lengkung huruf & perspektif 4 titik
│       ├── colors.rs               # Utilitas matematika warna & luminansi
│       ├── repair.rs               # Smart Repair (harmonic, textureFill, bridge, outlineMask)
│       └── batch.rs                # Pipeline batch multi-balon & pengurutan baca
├── app/                            # Aplikasi Android (id.impura.inkora, minSdk 26, targetSdk 35)
│   ├── build.gradle.kts
│   └── src/main/
│       ├── assets/fonts/           # 7 font .ttf lokal Inkora
│       ├── jniLibs/                # Output libinkora_core.so dari cargo-ndk (di-gitignore)
│       └── java/id/impura/inkora/
│           ├── nativebridge/       # Wrapper JNI & kode status bahasa Indonesia
│           ├── engine/             # ImageEngine + RgbaBuffer di Dispatchers.Default
│           ├── editor/             # Model font, ROI patch, & kontrak arsitektur
│           └── ui/                 # Jetpack Compose Material 3 & tema Inkora
└── .github/workflows/
    └── build-apk.yml               # CI/CD: cargo test -> cargo-ndk -> JUnit -> APK -> GitHub Releases
```

---

## Mengunduh APK dari GitHub Releases

Setiap push ke `main` (atau menjalankan workflow **Build Inkora Mobile APK** secara manual di tab **Actions**) akan mengunggah berkas `.apk` mentah langsung ke halaman **Releases** (`latest-build`) tanpa dibungkus `.zip`:
- `Inkora-Mobile-arm64-v8a-release.apk` *(direkomendasikan untuk dipasang di HP)*
- `Inkora-Mobile-arm64-v8a-debug.apk`

---

## Mengatur Signing Keystore Permanen (Opsional di GitHub Secrets)

Selama fase awal, CI sudah menjaga konsistensi fallback keystore antar-build lewat cache sehingga pembaruan APK tidak bentrok signature. Untuk memakai keystore rilis pribadi yang permanen, tambahkan 4 **Repository Secrets** di **Settings → Secrets and variables → Actions**:

1. `INKORA_KEYSTORE_BASE64` — isi file `.jks`/`.keystore` yang di-encode Base64 (`base64 -w0 release.jks`)
2. `INKORA_KEYSTORE_PASSWORD` — kata sandi keystore
3. `INKORA_KEY_ALIAS` — nama alias kunci
4. `INKORA_KEY_PASSWORD` — kata sandi kunci

Begitu keempat secret terisi, CI otomatis menandatangani `Inkora-Mobile-arm64-v8a-release.apk` dengan keystore tersebut.

---

## Kontrak Arsitektur Menuju Fase 2–4 (TODO)

- [ ] **ROI Crop Aman (`cleaner.rs`, `bubbles.rs`, `repair.rs`):** Gunakan pass *downsampled* (`step = ceil(W / 820)`) untuk `scan()`/`analyse()`, perluas ROI otomatis bila flood-fill menyentuh tepi kotak kerja agar balon besar/`system panel` tidak terpotong, dan selalu kembalikan offset `(roiX, roiY)` terhadap resolusi asli.
- [ ] **Kontrak Alpha Piksel (`effects.rs`):** Tegakkan dan uji perbedaan `Straight RGBA8` vs `Premultiplied RGBA8` pada `Warp` teks bergaris luar (*stroke*) dan gradasi semi-transparan.
- [ ] **Undo Hemat RAM & Disk:** Simpan snapshot Undo raster di `cacheDir` secara *lossless* hanya untuk patch ROI yang berubah (maks 40 langkah / 9 revisi latar).
- [ ] **Batas Thread `rayon` (`batch.rs`):** Batasi thread pool `rayon` ke 2–4 thread agar aman terhadap RAM dan suhu HP.
- [ ] **Parser `.inkora` Streaming:** Baca berkas `.inkora` yang berisi gambar Base64 besar secara aman dengan pembatasan dimensi (`<= 43 MP`, sisi `<= 32.767 px`).
