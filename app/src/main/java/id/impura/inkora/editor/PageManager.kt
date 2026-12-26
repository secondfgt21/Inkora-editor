package id.impura.inkora.editor

import android.graphics.Bitmap
import android.graphics.BitmapFactory
import java.io.File
import java.io.FileOutputStream
import java.util.UUID

/**
 * Representasi satu halaman dalam proyek multi-halaman.
 *
 * Isolasi `layers`, `selectedLayerId`, `multiQueue`, dan `undoManager` per halaman.
 * Untuk mitigasi RAM/OOM, bitmap halaman yang tidak aktif disimpan sebagai PNG lossless di
 * `cacheDir/inkora_pages/` dan dibebaskan dari heap JVM sampai halaman dibuka kembali.
 */
class EditorPageRecord(
    val id: String = UUID.randomUUID().toString(),
    var title: String,
    var width: Int,
    var height: Int,
    var layers: List<TextLayer> = emptyList(),
    var selectedLayerId: String? = null,
    var panels: List<PanelLayer> = emptyList(),
    var selectedPanelId: String? = null,
    var multiQueue: List<QueuedRegion> = emptyList(),
    val undoManager: UndoManager<Bitmap>,
    val cachePngFile: File,
    var activeBitmap: Bitmap? = null
) {
    fun flushBitmapToDisk(recycleRam: Boolean) {
        val bmp = activeBitmap ?: return
        if (bmp.isRecycled) {
            activeBitmap = null
            return
        }
        cachePngFile.parentFile?.mkdirs()
        FileOutputStream(cachePngFile).use { out ->
            bmp.compress(Bitmap.CompressFormat.PNG, 100, out)
        }
        width = bmp.width
        height = bmp.height
        if (recycleRam) {
            bmp.recycle()
            activeBitmap = null
        }
    }

    fun ensureLoadedBitmap(): Bitmap {
        val existing = activeBitmap
        if (existing != null && !existing.isRecycled) return existing
        val opts = BitmapFactory.Options().apply {
            inPreferredConfig = Bitmap.Config.ARGB_8888
            inMutable = true
            inScaled = false
        }
        val decoded = if (cachePngFile.isFile) {
            BitmapFactory.decodeFile(cachePngFile.absolutePath, opts)
        } else {
            null
        }
        val mutable = when {
            decoded == null -> Bitmap.createBitmap(width.coerceAtLeast(1), height.coerceAtLeast(1), Bitmap.Config.ARGB_8888)
            decoded.config == Bitmap.Config.ARGB_8888 && decoded.isMutable -> decoded
            else -> decoded.copy(Bitmap.Config.ARGB_8888, true).also { decoded.recycle() }
        }
        activeBitmap = mutable
        width = mutable.width
        height = mutable.height
        return mutable
    }

    fun cleanupFilesAndRam() {
        undoManager.clear()
        activeBitmap?.let { if (!it.isRecycled) it.recycle() }
        activeBitmap = null
        runCatching { if (cachePngFile.exists()) cachePngFile.delete() }
    }
}

data class PageSummaryItem(
    val index: Int,
    val id: String,
    val title: String,
    val width: Int,
    val height: Int,
    val layerCount: Int,
    val multiCount: Int,
    val isActive: Boolean
)

/**
 * Pengelola daftar halaman proyek multi-halaman:
 * Tambah, Duplikat, Hapus, pindah halaman (Sebelumnya/Berikutnya/pilih indeks),
 * dengan offload otomatis bitmap halaman non-aktif ke `cacheDir` (PNG lossless) agar bebas OOM.
 */
class PageManager(
    private val cacheRoot: File
) {
    private val pagesDir = File(cacheRoot, "inkora_pages").apply { mkdirs() }
    private val undoRootDir = File(cacheRoot, "inkora_undo").apply { mkdirs() }

    private val pages = ArrayList<EditorPageRecord>()
    var activeIndex: Int = 0
        private set

    val pageCount: Int get() = pages.size
    val currentPage: EditorPageRecord get() = pages[activeIndex]

    fun initWithFirstPage(title: String, bitmap: Bitmap): EditorPageRecord {
        clearAll()
        val rec = createRecord(title, bitmap)
        pages.add(rec)
        activeIndex = 0
        return rec
    }

    fun summaries(): List<PageSummaryItem> = pages.mapIndexed { idx, p ->
        PageSummaryItem(
            index = idx,
            id = p.id,
            title = p.title,
            width = p.width,
            height = p.height,
            layerCount = p.layers.size + p.panels.size,
            multiCount = p.multiQueue.size,
            isActive = idx == activeIndex
        )
    }

    /** Simpan state UI halaman aktif saat ini sebelum berpindah / menambah halaman. */
    fun syncActiveState(
        layers: List<TextLayer>,
        selectedLayerId: String?,
        multiQueue: List<QueuedRegion>,
        panels: List<PanelLayer> = emptyList(),
        selectedPanelId: String? = null
    ) {
        if (pages.isEmpty()) return
        val cur = pages[activeIndex]
        cur.layers = layers
        cur.selectedLayerId = selectedLayerId
        cur.multiQueue = multiQueue
        cur.panels = panels
        cur.selectedPanelId = selectedPanelId
    }

    /** Menambahkan halaman baru dan langsung mengaktifkannya (offload halaman lama ke disk bila perlu). */
    fun addPage(title: String, bitmap: Bitmap): EditorPageRecord {
        offloadInactivePages(keepIndex = -1)
        val rec = createRecord(title, bitmap)
        pages.add(rec)
        activeIndex = pages.lastIndex
        return rec
    }

    /** Menduplikasi halaman aktif (bitmap, layer, panel, antrean Multi) dengan `UndoManager` terpisah. */
    fun duplicateCurrentPage(): EditorPageRecord {
        val cur = currentPage
        val srcBmp = cur.ensureLoadedBitmap()
        val copyBmp = srcBmp.copy(Bitmap.Config.ARGB_8888, true)
        offloadInactivePages(keepIndex = -1)
        val dup = createRecord("${cur.title} (Salinan)", copyBmp).apply {
            layers = cur.layers.map { it.copy(id = UUID.randomUUID().toString(), quad = it.quad?.copyOf()) }
            selectedLayerId = null
            panels = cur.panels.map { it.copy(id = UUID.randomUUID().toString()) }
            selectedPanelId = null
            multiQueue = cur.multiQueue.map {
                it.copy(
                    id = UUID.randomUUID().toString(),
                    profile = it.profile?.copyOf(),
                    outline = it.outline?.copyOf()
                )
            }
        }
        val insertAt = activeIndex + 1
        pages.add(insertAt, dup)
        activeIndex = insertAt
        return dup
    }

    /** Berpindah ke halaman [targetIndex]; offload bitmap halaman sebelumnya ke PNG di `cacheDir`. */
    fun switchTo(targetIndex: Int): EditorPageRecord {
        if (targetIndex !in pages.indices) return currentPage
        if (targetIndex == activeIndex) {
            currentPage.ensureLoadedBitmap()
            return currentPage
        }
        offloadInactivePages(keepIndex = targetIndex)
        activeIndex = targetIndex
        val target = pages[activeIndex]
        target.ensureLoadedBitmap()
        return target
    }

    /** Menghapus halaman pada [index] beserta seluruh file cache & undo-nya. Sisakan minimal 1 halaman. */
    fun deletePage(index: Int): EditorPageRecord? {
        if (pages.size <= 1 || index !in pages.indices) return null
        val removed = pages.removeAt(index)
        removed.cleanupFilesAndRam()
        activeIndex = when {
            activeIndex > index -> activeIndex - 1
            activeIndex >= pages.size -> pages.lastIndex
            else -> activeIndex
        }
        val cur = pages[activeIndex]
        cur.ensureLoadedBitmap()
        return cur
    }

    fun clearAll() {
        pages.forEach { it.cleanupFilesAndRam() }
        pages.clear()
        activeIndex = 0
    }

    /** Daftar seluruh halaman untuk ekspor massal atau simpan `.inkora`. */
    fun allPages(): List<EditorPageRecord> = pages.toList()

    /** Memastikan berkas PNG halaman pada [index] sudah tersimpan di disk tanpa membuang bitmap aktif. */
    fun ensurePagePngFile(index: Int): File {
        val rec = pages[index]
        if (rec.activeBitmap != null) {
            rec.flushBitmapToDisk(recycleRam = false)
        }
        return rec.cachePngFile
    }

    /** Mengganti seluruh isi proyek dengan halaman-halaman yang dimuat dari `.inkora`. */
    fun loadLoadedPages(loaded: List<LoadedPageData>, targetActiveIndex: Int): EditorPageRecord {
        clearAll()
        loaded.forEachIndexed { idx, lp ->
            val id = UUID.randomUUID().toString()
            val undoDir = File(undoRootDir, "page_$id")
            val pngFile = File(pagesDir, "page_$id.png")
            lp.imageFile.copyTo(pngFile, overwrite = true)
            runCatching { lp.imageFile.delete() }
            val rec = EditorPageRecord(
                id = id,
                title = lp.title,
                width = lp.width.coerceAtLeast(1),
                height = lp.height.coerceAtLeast(1),
                layers = lp.layers,
                selectedLayerId = null,
                panels = lp.panels,
                selectedPanelId = null,
                multiQueue = lp.multiQueue,
                undoManager = UndoManager(cacheDir = undoDir, storage = BitmapPngPatchStorage),
                cachePngFile = pngFile,
                activeBitmap = null
            )
            pages.add(rec)
            if (idx == targetActiveIndex) {
                rec.ensureLoadedBitmap()
            }
        }
        activeIndex = targetActiveIndex.coerceIn(0, pages.lastIndex)
        return pages[activeIndex].apply { ensureLoadedBitmap() }
    }

    private fun offloadInactivePages(keepIndex: Int) {
        pages.forEachIndexed { idx, p ->
            if (idx != keepIndex && p.activeBitmap != null) {
                p.flushBitmapToDisk(recycleRam = true)
            }
        }
    }

    private fun createRecord(title: String, bitmap: Bitmap): EditorPageRecord {
        val id = UUID.randomUUID().toString()
        val undoDir = File(undoRootDir, "page_$id")
        val pngFile = File(pagesDir, "page_$id.png")
        return EditorPageRecord(
            id = id,
            title = title,
            width = bitmap.width,
            height = bitmap.height,
            undoManager = UndoManager(cacheDir = undoDir, storage = BitmapPngPatchStorage),
            cachePngFile = pngFile,
            activeBitmap = bitmap
        )
    }
}
