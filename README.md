# Inkora Mobile

Aplikasi Android native **Inkora** (editor pembersih balon & *typesetting* webtoon/komik) dengan arsitektur hybrid **Kotlin (Jetpack Compose Material 3) + Rust (`cargo-ndk` & JNI)**.

- **Offline-first:** Seluruh fitur penyuntingan, pembersihan balon, *smart repair*, *typesetting*, *warp*, proyek `.inkora`, dan ekspor berjalan **100% lokal di perangkat tanpa internet**. Izin `INTERNET` hanya digunakan oleh fitur **Cek & Update Otomatis (In-App Updater)** dari GitHub Releases.
- **Arsip Web V5:** Snapshot aplikasi web asli **Inkora V5** tersimpan utuh pada branch/tag `web-v5-ref` serta di folder referensi read-only `reference/Inkora-editor-main/` (tidak dimasukkan ke dalam APK).

---

## Fitur Utama (Fase 1–4 + In-App Updater)

- **`Bersih` (Pembersih Balon Otomatis):** Deteksi balon berbasis Rust (`bubbles.rs` & `cleaner.rs`), dukungan balon kembar, panel `system` biru-sian (interpolasi harmonik/gradasi), latar gelap otomatis teks kontras, serta opsi *Bersihkan saat diisi*.
- **`Pulihkan` (Smart Repair Manual):** Seleksi **Kuas** (*Gabungkan sapuan*) & **Kotak**, 5 filter target (`all`, `outline`, `outlineBlack`, `dark`, `light`), `seal` & `spread`, 4 metode inpainting (`auto`, `texture`, `line`, `gradient`), **Auto Ink**, serta **Tahan untuk lihat awal** (*hold-to-peek*).
- **`Kuas` & `Pipet`:** Kuas cat solid, mode **Kloning (*Clone Stamp*)** dengan penanda crosshair sumber, dan **Pipet Warna Loupe 11×11 piksel** live `#HEX`.
- **`Teks` & `Properti` (`Typeset` + `Warp`):**
  - Algoritma *typesetting* DP 8 pola baris (*Otomatis, Oval, Kotak, Berlian, Piramida, Terbalik, Jam pasir, Manual*) dengan pemenggalan kata Indonesia/Inggris.
  - 7 font lokal bawaan (`assets/fonts/`) + impor font `.ttf`/`.otf` pengguna.
  - Gradasi isi & garis luar (*stroke*), bayangan, **8 efek lengkung**, dan **perspektif 4 sudut (`quad`)** dengan sampling bilinear *premultiplied RGBA8* di Rust (`effects.rs`).
- **`Multi`, `Naskah`, & `Gaya balon`:**
  - Antrean multi-balon (**Ketuk**, **Area**, **Pindai** `ltr`/`rtl`), pembersihan massal dalam 1 panggilan JNI paralel (`batch.rs` dengan thread pool `rayon` terbatas 2–4 thread + `CancelToken`), dan *Rapikan balon satu halaman*.
  - Impor naskah `.txt`, `.tsv` (kolom terakhir), dan `.srt` (strip nomor urut & timestamp).
  - Koleksi hingga 60 preset **Gaya balon** (`inkoraStyles: 1`) per jenis balon dengan *Gaya Utama* & ekspor/impor `Inkora-Gaya.json`.
- **Multi-Halaman, Undo/Redo, & Pratinjau:**
  - Impor banyak gambar sekaligus (`PickMultipleVisualMedia`), halaman latihan prosedural **Latihan Multi V5**, offload bitmap halaman non-aktif ke PNG lossless di `cacheDir`.
  - Undo/Redo per halaman hingga 40 langkah (*coalescing* 700 ms) berbasis patch ROI PNG lossless di `cacheDir`.
  - Mode **Pratinjau Layar Penuh** bebas toolbar dengan pinch-zoom & pan.
- **Ekspor 5 Mode & Proyek `.inkora`:**
  - Ekspor resolusi penuh: `PNG`, `JPEG`, `WebP`, `PNG Teks Transparan`, dan `PNG Latar Tanpa Teks` ke Galeri (`MediaStore` API 29+ / `CreateDocument` API 26–28) atau **Bagikan** lewat Sharesheet (`FileProvider`), baik halaman aktif maupun semua halaman.
  - Simpan/Buka berkas proyek `.inkora` secara **streaming** (`JsonReader`/`JsonWriter` + decode Base64 ke file sementara) agar aman dari OOM dan kompatibel dengan font proyek web.
- **Cek & Update Otomatis (In-App Updater):**
  - Pengecekan otomatis senyap saat aplikasi dibuka + tombol manual **"Cek Update"** di menu **Proyek**.
  - Unduh APK langsung dari GitHub Releases (`latest-build`) dengan progress bar, tombol Batal, **verifikasi checksum SHA-256**, dan pemasangan lewat `FileProvider`.

---

## Stack & Struktur Folder

```text
.
├── reference/Inkora-editor-main/   # Arsip kode web asli Inkora V5 (read-only, tag web-v5-ref, di luar APK)
├── notices/                        # Lisensi SIL OFL 7 font lokal & Lucide ISC
├── rust_core/                      # Crate inti Rust: crate-type = ["cdylib", "rlib"]
│   ├── .cargo/config.toml          # Linker flag 16 KB page alignment (-Wl,-z,max-page-size=16384)
│   ├── Cargo.toml
│   └── src/
│       ├── lib.rs                  # Ekspor JNI aman (std::panic::catch_unwind)
│       ├── cleaner.rs              # Pembersih balon & morfologi piksel (Straight RGBA8)
│       ├── bubbles.rs              # Deteksi siluet, pemisahan balon kembar, profil 41-chord, scan()
│       ├── effects.rs              # Warp 8 lengkung & perspektif 4 titik (Premultiplied RGBA8)
│       ├── colors.rs               # Matematika warna, HSV, & luminansi
│       ├── repair.rs               # Smart Repair (harmonic, textureFill, bridge, outlineMask, autoInk)
│       └── batch.rs                # Pipeline batch paralel rayon (2–4 thread) & urutan baca ltr/rtl
├── app/                            # Aplikasi Android (id.impura.inkora, arm64-v8a, minSdk 26, targetSdk 35)
│   ├── build.gradle.kts            # Auto-versioning (INKORA_VERSION_CODE/NAME) & signing Secrets
│   └── src/main/
│       ├── AndroidManifest.xml     # Izin minimal (INTERNET, REQUEST_INSTALL_PACKAGES) & FileProvider
│       ├── assets/fonts/           # 7 font .ttf lokal Inkora
│       ├── jniLibs/                # Output libinkora_core.so dari cargo-ndk (di-gitignore)
│       └── java/id/impura/inkora/
│           ├── nativebridge/       # Wrapper JNI, NativeJsonParser, & kode status Bahasa Indonesia
│           ├── engine/             # ImageEngine + RustImageEngine di Dispatchers.Default
│           ├── editor/             # TypesetEngine, UndoManager, RepairMaskHelper, MultiRegionManager,
│           │                       # ScriptParser, BubbleStyleStore, PageManager, ExportManager,
│           │                       # ProjectStorage, DemoPages, & AppUpdater
│           └── ui/                 # Jetpack Compose Material 3: EditorScreen, EditorCanvas,
│                                   # TextRenderer, ToolPanels, MultiAndStyleSheets,
│                                   # ExportAndProjectSheets, ColorPickerSheet, UpdateDialog, & tema
└── .github/workflows/
    └── build-apk.yml               # CI/CD: cargo test -> cargo-ndk (16 KB check) -> JUnit -> APK + version.json -> GitHub Releases
```

---

## Build Lokal & CI/CD (GitHub Actions)

- **Target utama:** Android `arm64-v8a`, `minSdk 26`, `targetSdk 35`, `compileSdk 35`, alignment halaman ELF **16 KB** (`-Wl,-z,max-page-size=16384`, diverifikasi otomatis di CI via `readelf`).
- **Auto-increment versi & `version.json`:**
  - Di CI, setiap run menghitung `VERSION_CODE = 10 + GITHUB_RUN_NUMBER` dan `VERSION_NAME = 1.0.<GITHUB_RUN_NUMBER>` lalu meneruskannya ke Gradle (`-PINKORA_VERSION_CODE` / `-PINKORA_VERSION_NAME`).
  - Workflow otomatis menghasilkan `version.json` berisi `versionCode`, `versionName`, `apkUrl`, `apkSize`, `sha256`, `notes`, dan `updatedAt`, lalu mengunggahnya bersama APK mentah ke GitHub Releases tag **`latest-build`**:
    - `Inkora-Mobile-arm64-v8a-release.apk` *(direkomendasikan untuk dipasang di HP)*
    - `Inkora-Mobile-arm64-v8a-debug.apk`
    - `version.json` *(manifest untuk In-App Updater)*
- **Verifikasi lokal cepat:**
  - Unit test Rust: `cargo test --locked` di `rust_core/`
  - Unit test Kotlin: `./gradlew testDebugUnitTest --no-daemon`

---

## Signing Keystore Permanen (GitHub Secrets)

Untuk menandatangani `Inkora-Mobile-arm64-v8a-release.apk` dengan keystore rilis permanen (agar In-App Updater dapat memperbarui aplikasi langsung di atas versi lama tanpa konflik signature), isi 4 **Repository Secrets** di **Settings → Secrets and variables → Actions**:

1. `INKORA_KEYSTORE_BASE64` — isi file `.jks`/`.keystore` yang di-encode Base64 (`base64 -w0 release.jks`)
2. `INKORA_KEYSTORE_PASSWORD` — kata sandi keystore
3. `INKORA_KEY_ALIAS` — nama alias kunci
4. `INKORA_KEY_PASSWORD` — kata sandi kunci

> **Penting:**
> - **Simpan cadangan file `.jks` dan kata sandinya di tempat aman** di luar GitHub. Kehilangan keystore berarti pembaruan di masa depan tidak dapat dipasang menimpa versi lama.
> - **Uninstall 1× saat beralih dari fallback keystore:** Jika di HP sebelumnya terpasang APK yang ditandatangani keystore fallback/debug CI, lakukan **uninstall 1×** sebelum memasang APK pertama yang memakai keystore permanen baru. Setelah itu, semua pembaruan berikutnya lewat **In-App Updater** akan berjalan mulus tanpa perlu uninstall lagi.
