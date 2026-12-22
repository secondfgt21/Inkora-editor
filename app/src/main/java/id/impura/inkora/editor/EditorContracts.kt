package id.impura.inkora.editor

/**
 * Daftar 7 font `.ttf` bawaan yang disalin dari `Inkora-editor-main/fonts/`
 * ke `app/src/main/assets/fonts/` (mempertahankan huruf besar asli nama berkas).
 */
enum class BundledFont(
    val familyName: String,
    val fileName: String,
    val isBoldVariant: Boolean = false
) {
    INKORA_COMIC("Inkora Comic", "InkoraComic.ttf"),
    DM_SANS_REGULAR("DM Sans", "DMSans_400Regular.ttf"),
    DM_SANS_BOLD("DM Sans", "DMSans_700Bold.ttf", isBoldVariant = true),
    BEBAS_NEUE("Bebas Neue", "BebasNeue_400Regular.ttf"),
    CAVEAT("Caveat", "Caveat_700Bold.ttf", isBoldVariant = true),
    BARLOW_CONDENSED("Barlow Condensed", "BarlowCondensed_700Bold.ttf", isBoldVariant = true),
    LORA("Lora", "Lora_400Regular.ttf");

    val assetPath: String
        get() = "fonts/$fileName"

    companion object {
        /**
         * Fallback font sistem desktop dari `editor.js` (`presets`) agar berkas proyek `.inkora`
         * yang dibuat di versi web tetap dapat dibuka mulus di Android.
         */
        enum class SystemFallbackKind { SANS_SERIF, SERIF, MONOSPACE }

        private val webSystemPresets: Map<String, SystemFallbackKind> = mapOf(
            "arial" to SystemFallbackKind.SANS_SERIF,
            "verdana" to SystemFallbackKind.SANS_SERIF,
            "georgia" to SystemFallbackKind.SERIF,
            "times new roman" to SystemFallbackKind.SERIF,
            "courier new" to SystemFallbackKind.MONOSPACE
        )

        fun resolveWebSystemFallback(fontFamily: String): SystemFallbackKind? =
            webSystemPresets[fontFamily.trim().lowercase()]
    }
}

/**
 * Kontrak arsitektur lintas-fase (Fase 2–4) untuk menjaga keamanan RAM, akurasi piksel,
 * dan paritas dengan Inkora Web V5 pada perangkat Android.
 *
 * TODO Arsitektur Fase 2–3:
 * 1. [RoiPatch]: Semua operasi lokal (`cleaner`, `bubbles.clean`, `repair`) hanya mengirim
 *    potongan kotak kerja + margin aman (atau pass *downsampled* `step = ceil(W/820)` untuk
 *    `scan()`), memperluas ROI otomatis bila flood-fill menyentuh tepi ROI, dan selalu
 *    mengembalikan offset `(roiX, roiY)` dalam koordinat gambar sumber penuh.
 * 2. [AlphaFormat]: `cleaner`/`bubbles`/`repair` beroperasi pada [AlphaFormat.STRAIGHT_RGBA8],
 *    sedangkan `effects.warp` wajib mendokumentasikan & menguji konversi stroke dan gradasi
 *    semi-transparan agar bebas halo gelap terhadap `Bitmap` Android.
 * 3. Undo Cache: Snapshot raster disimpan secara *lossless* (PNG/WebP lossless) berupa patch
 *    [RoiPatch] di `context.cacheDir` (maks 40 langkah / 9 revisi latar), bukan di heap JVM.
 * 4. Batas Paralelisme: Pool thread `rayon` di `rust_core/src/batch.rs` dibatasi ke
 *    [MAX_RAYON_BATCH_THREADS] (2–4 thread) untuk mencegah lonjakan RAM & throttling termal.
 * 5. Parser `.inkora`: Pembacaan berkas proyek `.inkora` yang memuat gambar Base64 besar wajib
 *    memakai streaming JSON reader + batas dimensi maksimum (`<= 43 MP`, sisi `<= 32.767 px`).
 */
object ArchitectureContracts {
    const val MAX_PAGE_PIXELS: Long = 43_000_000L
    const val MAX_PAGE_DIMENSION: Int = 32_767
    const val MAX_REPAIR_ROI_PIXELS: Int = 1_900_000
    const val REPAIR_CONTEXT_MARGIN_PX: Int = 100
    const val MAX_UNDO_STEPS: Int = 40
    const val MAX_UNIQUE_RASTER_REVISIONS: Int = 9
    const val MAX_RAYON_BATCH_THREADS: Int = 3
}

enum class AlphaFormat {
    STRAIGHT_RGBA8,
    PREMULTIPLIED_RGBA8
}

data class RoiPatch(
    val roiX: Int,
    val roiY: Int,
    val width: Int,
    val height: Int
)
