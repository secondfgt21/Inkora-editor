package id.impura.inkora.ui.editor

import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.net.Uri
import android.os.Build
import android.provider.OpenableColumns
import androidx.activity.compose.BackHandler
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.PickVisualMediaRequest
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.FormatAlignLeft
import androidx.compose.material.icons.automirrored.filled.FormatAlignRight
import androidx.compose.material.icons.automirrored.filled.Redo
import androidx.compose.material.icons.automirrored.filled.Undo
import androidx.compose.material.icons.filled.AddPhotoAlternate
import androidx.compose.material.icons.filled.AutoAwesome
import androidx.compose.material.icons.filled.AutoFixHigh
import androidx.compose.material.icons.filled.Brush
import androidx.compose.material.icons.filled.ChevronLeft
import androidx.compose.material.icons.filled.ChevronRight
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.Colorize
import androidx.compose.material.icons.filled.Delete
import androidx.compose.material.icons.filled.Description
import androidx.compose.material.icons.filled.Folder
import androidx.compose.material.icons.filled.FormatAlignCenter
import androidx.compose.material.icons.filled.FormatBold
import androidx.compose.material.icons.filled.FormatItalic
import androidx.compose.material.icons.filled.FormatUnderlined
import androidx.compose.material.icons.filled.Fullscreen
import androidx.compose.material.icons.filled.FullscreenExit
import androidx.compose.material.icons.filled.GridView
import androidx.compose.material.icons.filled.Healing
import androidx.compose.material.icons.filled.Layers
import androidx.compose.material.icons.filled.SaveAlt
import androidx.compose.material.icons.filled.Style
import androidx.compose.material.icons.filled.TextFields
import androidx.compose.material.icons.filled.Tune
import androidx.compose.material3.AssistChip
import androidx.compose.material3.Button
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FilterChip
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Slider
import androidx.compose.material3.SnackbarHost
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.Surface
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import id.impura.inkora.BuildConfig
import id.impura.inkora.editor.AndroidTextMeasurer
import id.impura.inkora.editor.AppUpdater
import id.impura.inkora.editor.ArchitectureContracts
import id.impura.inkora.editor.AutoCleanScope
import id.impura.inkora.editor.RemoteVersionInfo
import id.impura.inkora.editor.UpdateCheckResult
import id.impura.inkora.editor.BatchProcessOutcome
import id.impura.inkora.editor.BrushMode
import id.impura.inkora.editor.BrushSettings
import id.impura.inkora.editor.BubbleStyleStore
import id.impura.inkora.editor.CanvasPaintOps
import id.impura.inkora.editor.DemoPages
import id.impura.inkora.editor.EditorPageRecord
import id.impura.inkora.editor.EditorTool
import id.impura.inkora.editor.ExportAndDecodeSafety
import id.impura.inkora.editor.ExportManager
import id.impura.inkora.editor.ExportMode
import id.impura.inkora.editor.HarvestBox
import id.impura.inkora.editor.HarvestRoiResult
import id.impura.inkora.editor.InkoraFontManager
import id.impura.inkora.editor.LastRepairSnapshot
import id.impura.inkora.editor.ManualPendingScript
import id.impura.inkora.editor.MultiPickMode
import id.impura.inkora.editor.MultiRegionManager
import id.impura.inkora.editor.MultiSettings
import id.impura.inkora.editor.PageManager
import id.impura.inkora.editor.ProjectPageSnapshot
import id.impura.inkora.editor.ProjectSnapshot
import id.impura.inkora.editor.ProjectStorage
import id.impura.inkora.editor.QueuedRegion
import id.impura.inkora.editor.RepairMaskHelper
import id.impura.inkora.editor.RepairSettings
import id.impura.inkora.editor.ScriptEntryKind
import id.impura.inkora.editor.ScriptParser
import id.impura.inkora.editor.ScriptQueueState
import id.impura.inkora.editor.TextAlignMode
import id.impura.inkora.editor.TextFlow
import id.impura.inkora.editor.TextLayer
import id.impura.inkora.editor.TypesetEngine
import id.impura.inkora.editor.UndoManager
import id.impura.inkora.editor.warpLabelIndonesian
import id.impura.inkora.engine.ImageEngine
import id.impura.inkora.engine.RgbaBuffer
import id.impura.inkora.engine.RustImageEngine
import id.impura.inkora.nativebridge.BubbleCleanMode
import id.impura.inkora.nativebridge.BubbleShape
import id.impura.inkora.nativebridge.EngineResult
import id.impura.inkora.nativebridge.NativeStatus
import id.impura.inkora.nativebridge.RepairMethod
import id.impura.inkora.nativebridge.WarpKind
import id.impura.inkora.ui.theme.InkoraBlue
import id.impura.inkora.ui.theme.InkoraBorder
import id.impura.inkora.ui.theme.InkoraDanger
import id.impura.inkora.ui.theme.InkoraInk
import id.impura.inkora.ui.theme.InkoraMuted
import id.impura.inkora.ui.theme.InkoraShade
import id.impura.inkora.ui.theme.InkoraTint
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.io.File
import kotlin.math.abs
import kotlin.math.ceil
import kotlin.math.max
import kotlin.math.min
import kotlin.math.roundToInt

private enum class ColorTarget(val title: String) {
    FILL("Warna Teks"),
    FILL_GRADIENT("Gradasi Teks (Akhir)"),
    STROKE("Warna Garis Tepi"),
    STROKE_GRADIENT("Gradasi Tepi (Akhir)"),
    SHADOW("Warna Bayangan"),
    BRUSH("Warna Kuas")
}

/**
 * Layar utama **Inkora Mobile Editor** (Fase 3A + 3B + 3C):
 * - Top bar: Impor, switcher Multi-Halaman (`Hal 1/N` + Prev/Next), Undo/Redo per halaman
 * - Kanvas 3 lapis + nomor antrean Multi + Loupe 11×11 + Clone crosshair
 * - Bottom bar scrollable: `Bersih`, `Pulihkan`, `Kuas`, `Multi`, `Teks`, `Properti`, `Naskah`, `Gaya`.
 */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun EditorScreen(
    engine: ImageEngine = remember { RustImageEngine() }
) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    val snackbarHostState = remember { SnackbarHostState() }

    val fontManager = remember(context) { InkoraFontManager(context) }
    val measurer = remember(fontManager) { AndroidTextMeasurer(fontManager) }
    val textRenderer = remember(fontManager, engine) { TextRenderer(fontManager, engine) }
    val styleStore = remember(context) {
        BubbleStyleStore(File(context.filesDir, "inkora_bubble_styles.json"))
    }
    val pageManager = remember(context) {
        PageManager(context.cacheDir).apply {
            initWithFirstPage("Latihan Multi V5", DemoPages.createPracticePage(fontManager))
        }
    }

    var currentPageRec by remember { mutableStateOf(pageManager.currentPage) }
    var pageCount by remember { mutableIntStateOf(pageManager.pageCount) }
    var pageIndex by remember { mutableIntStateOf(pageManager.activeIndex) }
    var pagesVersion by remember { mutableIntStateOf(0) }

    var baseBitmap by remember { mutableStateOf(currentPageRec.ensureLoadedBitmap()) }
    var maskBitmap by remember {
        mutableStateOf(Bitmap.createBitmap(baseBitmap.width, baseBitmap.height, Bitmap.Config.ARGB_8888))
    }
    var bitmapRevision by remember { mutableIntStateOf(0) }
    var maskRevision by remember { mutableIntStateOf(0) }

    var layers by remember { mutableStateOf<List<TextLayer>>(emptyList()) }
    var selectedLayerId by remember { mutableStateOf<String?>(null) }
    var multiQueue by remember { mutableStateOf<List<QueuedRegion>>(emptyList()) }
    var renderedLayers by remember { mutableStateOf<Map<String, RenderedTextBitmap>>(emptyMap()) }

    var activeTool by remember { mutableStateOf(EditorTool.CLEAN) }
    var cleanMode by remember { mutableStateOf(BubbleCleanMode.STANDARD) }
    var cleanOnInsert by remember { mutableStateOf(true) }

    // State Fase 3B
    var repairSettings by remember { mutableStateOf(RepairSettings()) }
    var pendingRepairBox by remember { mutableStateOf<HarvestBox?>(null) }
    var autoInkPickMode by remember { mutableStateOf(false) }
    var lastRepairSnapshot by remember { mutableStateOf<LastRepairSnapshot?>(null) }
    var isPeekingOriginal by remember { mutableStateOf(false) }
    var showRepairOptionsSheet by remember { mutableStateOf(false) }

    var brushSettings by remember { mutableStateOf(BrushSettings()) }
    var cloneSource by remember { mutableStateOf<Pair<Float, Float>?>(null) }
    var pickingCloneSource by remember { mutableStateOf(false) }
    var showBrushOptionsSheet by remember { mutableStateOf(false) }

    var eyedropperTarget by remember { mutableStateOf<ColorTarget?>(null) }
    var toolBeforeEyedropper by remember { mutableStateOf(EditorTool.BRUSH) }
    var reopenPropertiesAfterEyedropper by remember { mutableStateOf(false) }

    // State Fase 3C: Multi, Naskah, Gaya balon, Multi-Halaman
    var multiSettings by remember { mutableStateOf(MultiSettings()) }
    var autoCleanScope by remember { mutableStateOf(AutoCleanScope.BALLOONS_ONLY) }
    var autoFillCleanToo by remember { mutableStateOf(false) }
    var matchSmallToRemaining by remember { mutableStateOf(false) }
    var manualScriptPending by remember { mutableStateOf<List<ManualPendingScript>>(emptyList()) }
    var scriptQueue by remember { mutableStateOf(ScriptQueueState()) }
    var styleStoreRevision by remember { mutableIntStateOf(0) }
    var showMultiQueueSheet by remember { mutableStateOf(false) }
    var showScriptSheet by remember { mutableStateOf(false) }
    var showStylesSheet by remember { mutableStateOf(false) }
    var showPagesSheet by remember { mutableStateOf(false) }
    var pendingAddPageFromGallery by remember { mutableStateOf(false) }

    // State Fase 4: Ekspor 5 mode, Proyek .inkora, Impor Multi, Pratinjau Layar Penuh
    var projectTitle by remember { mutableStateOf("Latihan Multi V5") }
    var hasUnsavedChanges by remember { mutableStateOf(false) }
    var rustEngineVersion by remember { mutableStateOf("Memeriksa...") }
    var isFullscreenPreview by remember { mutableStateOf(false) }
    var showExportSheet by remember { mutableStateOf(false) }
    var showProjectSheet by remember { mutableStateOf(false) }
    var pendingConfirmMessage by remember { mutableStateOf<String?>(null) }
    var pendingConfirmAction by remember { mutableStateOf<(() -> Unit)?>(null) }
    var pendingLegacyExport by remember { mutableStateOf<Pair<ExportMode, Int>?>(null) }

    // State In-App Updater (GitHub Releases latest-build)
    var availableUpdate by remember { mutableStateOf<RemoteVersionInfo?>(null) }
    var isCheckingUpdate by remember { mutableStateOf(false) }
    var isDownloadingUpdate by remember { mutableStateOf(false) }
    var updateDownloadProgress by remember { mutableIntStateOf(0) }
    var updateError by remember { mutableStateOf<String?>(null) }
    var downloadedApkFile by remember { mutableStateOf<File?>(null) }
    var needsInstallPermission by remember { mutableStateOf(false) }
    var updateDownloadJob by remember { mutableStateOf<Job?>(null) }

    var showPropertiesSheet by remember { mutableStateOf(false) }
    var colorPickerTarget by remember { mutableStateOf<ColorTarget?>(null) }
    var availableFonts by remember { mutableStateOf(fontManager.availableFamilies()) }

    var undoVersion by remember { mutableIntStateOf(0) }
    var activeJob by remember { mutableStateOf<Job?>(null) }
    var busyMessage by remember { mutableStateOf<String?>(null) }

    val activeUndoManager: UndoManager<Bitmap> = currentPageRec.undoManager

    LaunchedEffect(engine) {
        rustEngineVersion = when (val ver = engine.getEngineVersion()) {
            is EngineResult.Success -> ver.data
            is EngineResult.Failure -> "Offline (${ver.code})"
        }
    }

    // Cek pembaruan otomatis sekali secara senyap saat aplikasi dibuka (diam bila offline/timeout/up-to-date).
    LaunchedEffect(Unit) {
        when (val result = AppUpdater.checkForUpdate(context, manual = false)) {
            is UpdateCheckResult.Available -> {
                updateError = null
                downloadedApkFile = null
                needsInstallPermission = false
                updateDownloadProgress = 0
                availableUpdate = result.info
            }
            else -> Unit
        }
    }

    LaunchedEffect(undoVersion) {
        if (undoVersion > 0) hasUnsavedChanges = true
    }

    DisposableEffect(Unit) {
        onDispose {
            activeJob?.cancel()
            lastRepairSnapshot?.recycle()
            pageManager.clearAll()
        }
    }

    // Sinkronkan state halaman aktif ke PageManager setiap kali berubah
    LaunchedEffect(layers, selectedLayerId, multiQueue) {
        pageManager.syncActiveState(layers, selectedLayerId, multiQueue)
    }

    LaunchedEffect(layers) {
        val updated = LinkedHashMap<String, RenderedTextBitmap>()
        for (layer in layers) {
            if (!layer.visible) continue
            val rendered = withContext(Dispatchers.Default) {
                textRenderer.renderLayer(layer)
            }
            if (rendered != null) {
                updated[layer.id] = rendered
            }
        }
        renderedLayers = updated
    }

    fun showToast(msg: String) {
        scope.launch {
            snackbarHostState.currentSnackbarData?.dismiss()
            snackbarHostState.showSnackbar(msg)
        }
    }

    fun bindActivePage(rec: EditorPageRecord) {
        activeJob?.cancel()
        lastRepairSnapshot?.recycle()
        lastRepairSnapshot = null
        isPeekingOriginal = false
        pendingRepairBox = null
        cloneSource = null
        pickingCloneSource = false

        currentPageRec = rec
        pageCount = pageManager.pageCount
        pageIndex = pageManager.activeIndex
        val bmp = rec.ensureLoadedBitmap()
        baseBitmap = bmp
        maskBitmap = Bitmap.createBitmap(bmp.width, bmp.height, Bitmap.Config.ARGB_8888)
        layers = rec.layers
        selectedLayerId = rec.selectedLayerId
        multiQueue = rec.multiQueue
        bitmapRevision++
        maskRevision++
        undoVersion++
        pagesVersion++
    }

    fun applyLayerEdit(
        updated: TextLayer,
        coalesceKey: String? = null,
        autoRefitIfBound: Boolean = false
    ) {
        val resolved = if (autoRefitIfBound && updated.bubble != null) {
            TypesetEngine.autoRefitIfBound(updated, measurer)
        } else {
            updated
        }
        val before = layers
        val next = before.map { if (it.id == resolved.id) resolved else it }
        activeUndoManager.recordLayerChange(before, selectedLayerId, next, selectedLayerId, coalesceKey)
        layers = next
        undoVersion++
    }

    fun applyColorToTarget(target: ColorTarget, argb: Int) {
        if (target == ColorTarget.BRUSH) {
            brushSettings = brushSettings.copy(colorArgb = argb)
            return
        }
        val sel = layers.firstOrNull { it.id == selectedLayerId } ?: return
        val updated = when (target) {
            ColorTarget.FILL -> sel.copy(colorArgb = argb)
            ColorTarget.FILL_GRADIENT -> sel.copy(gradientToArgb = argb)
            ColorTarget.STROKE -> sel.copy(strokeColorArgb = argb)
            ColorTarget.STROKE_GRADIENT -> sel.copy(strokeGradientToArgb = argb)
            ColorTarget.SHADOW -> sel.copy(shadowColorArgb = argb)
            ColorTarget.BRUSH -> sel
        }
        applyLayerEdit(updated)
    }

    fun startEyedropper(target: ColorTarget, fromProperties: Boolean) {
        eyedropperTarget = target
        toolBeforeEyedropper = if (activeTool == EditorTool.EYEDROPPER) toolBeforeEyedropper else activeTool
        reopenPropertiesAfterEyedropper = fromProperties
        showPropertiesSheet = false
        showBrushOptionsSheet = false
        colorPickerTarget = null
        activeTool = EditorTool.EYEDROPPER
        showToast("Sentuh & seret di kanvas untuk mengambil warna.")
    }

    fun clearRepairMask() {
        CanvasPaintOps.clearMask(maskBitmap)
        pendingRepairBox = null
        maskRevision++
    }

    // --- Fase 3C: Multi Balon (Ketuk, Area, Pindai, Batch Clean + Rollback, Rapikan Halaman) ---

    fun handleMultiTap(ix: Double, iy: Double) {
        // Jika mengetuk region yang sudah ada di antrean -> lepas pilihan (multi.js)
        val existingIdx = multiQueue.indexOfFirst { r ->
            abs(ix - r.x) < r.w * 0.5 && abs(iy - r.y) < r.h * 0.5
        }
        if (existingIdx >= 0) {
            multiQueue = multiQueue.toMutableList().apply { removeAt(existingIdx) }
            showToast("Balon #${existingIdx + 1} dilepas dari antrean.")
            return
        }
        if (activeJob?.isActive == true) return
        activeJob = scope.launch {
            busyMessage = "Mendeteksi balon..."
            try {
                val bmp = baseBitmap
                val rgbaBuf = withContext(Dispatchers.Default) { RgbaBuffer.fromBitmap(bmp) }
                val direct = withContext(Dispatchers.Default) { rgbaBuf.toDirectByteBuffer() }
                val res = engine.detectAndCleanBubble(
                    pageDirect = direct,
                    width = bmp.width,
                    height = bmp.height,
                    tapX = ix,
                    tapY = iy,
                    tolerance = multiSettings.tolerance,
                    seal = 0,
                    cleanMode = BubbleCleanMode.DETECT_ONLY,
                    repairMethod = RepairMethod.AUTO
                )
                when (res) {
                    is EngineResult.Failure -> if (res.code != NativeStatus.ERR_CANCELLED) showToast(res.message)
                    is EngineResult.Success -> {
                        val meta = res.data.metadata
                        if (!res.data.found || meta == null) {
                            showToast("Balon tidak terdeteksi. Gunakan mode Area untuk pilih manual.")
                        } else {
                            val cand = QueuedRegion.fromMetadata(meta, seedX = ix, seedY = iy)
                            if (MultiRegionManager.isDuplicate(cand, multiQueue)) {
                                showToast("Balon ini sudah ada di antrean.")
                            } else {
                                multiQueue = multiQueue + cand
                                showToast("Balon #${multiQueue.size} (${BubbleStyleStore.kindLabelIndonesian(cand.kind)}) ditambahkan.")
                            }
                        }
                    }
                }
            } finally {
                busyMessage = null
                activeJob = null
            }
        }
    }

    fun handleMultiBoxFinished(x0: Float, y0: Float, x1: Float, y1: Float) {
        val bmp = baseBitmap
        val l = min(x0, x1).coerceIn(0f, bmp.width.toFloat())
        val t = min(y0, y1).coerceIn(0f, bmp.height.toFloat())
        val r = max(x0, x1).coerceIn(l, bmp.width.toFloat())
        val b = max(y0, y1).coerceIn(t, bmp.height.toFloat())
        val bw = (r - l).toDouble()
        val bh = (b - t).toDouble()
        val cx = (l + r) / 2.0
        val cy = (t + b) / 2.0

        if (bw < 6.0 || bh < 6.0) {
            val hitIdx = multiQueue.indexOfFirst { reg -> abs(reg.x - cx) < reg.w / 2.0 && abs(reg.y - cy) < reg.h / 2.0 }
            if (hitIdx >= 0) {
                multiQueue = multiQueue.toMutableList().apply { removeAt(hitIdx) }
                showToast("Balon #${hitIdx + 1} dilepas.")
            } else {
                showToast("Seret untuk membuat kotak seleksi.")
            }
            return
        }

        if (multiSettings.pickMode == MultiPickMode.AREA) {
            if (bw >= bmp.width && bh >= bmp.height && multiSettings.autoClean) {
                showToast("Sisakan sedikit latar di luar kotak sebagai sampel warna.")
                return
            }
            if (bw * bh > MultiRegionManager.MAX_MANUAL_AREA_PIXELS) {
                showToast("Buat kotak lebih rapat di sekitar tulisan (< 1,8 MP).")
                return
            }
            val sampleX = (l.toInt() - 1).coerceIn(0, bmp.width - 1)
            val sampleY = t.toInt().coerceIn(0, bmp.height - 1)
            val bgPx = bmp.getPixel(sampleX, sampleY)
            val manualReg = QueuedRegion(
                x = cx,
                y = cy,
                w = bw,
                h = bh,
                kind = multiSettings.areaKind,
                shape = BubbleShape.RECT,
                manual = true,
                bgR = (bgPx ushr 16) and 0xFF,
                bgG = (bgPx ushr 8) and 0xFF,
                bgB = bgPx and 0xFF
            )
            multiQueue = multiQueue + manualReg
            showToast("Area #${multiQueue.size} ditambahkan.")
            return
        }

        // Mode PINDAI: panggil ImageEngine.scanBalloons (terurut ltr/rtl + CancelToken)
        if (activeJob?.isActive == true) return
        activeJob = scope.launch {
            busyMessage = "Memindai balon (${if (multiSettings.rtl) "RTL" else "LTR"})..."
            try {
                val rgbaBuf = withContext(Dispatchers.Default) { RgbaBuffer.fromBitmap(bmp) }
                val direct = withContext(Dispatchers.Default) { rgbaBuf.toDirectByteBuffer() }
                val res = engine.scanBalloons(
                    pageDirect = direct,
                    width = bmp.width,
                    height = bmp.height,
                    boxX = cx,
                    boxY = cy,
                    boxW = bw,
                    boxH = bh,
                    tolerance = multiSettings.tolerance,
                    rtl = multiSettings.rtl
                )
                when (res) {
                    is EngineResult.Failure -> {
                        if (res.code == NativeStatus.ERR_CANCELLED) showToast("Pemindaian dibatalkan.")
                        else showToast(res.message)
                    }
                    is EngineResult.Success -> {
                        val incoming = res.data.items
                            .map { QueuedRegion.fromMetadata(it) }
                            .filterNot { MultiRegionManager.isDuplicate(it, multiQueue) }
                        if (incoming.isEmpty()) {
                            showToast("Tidak ada balon baru. Gunakan Area untuk memilih manual.")
                        } else {
                            val ordered = MultiRegionManager.sortReadingOrder(incoming, multiSettings.rtl)
                            multiQueue = multiQueue + ordered
                            showToast("${ordered.size} balon ditambahkan. Periksa urutan baca.")
                        }
                    }
                }
            } finally {
                busyMessage = null
                activeJob = null
            }
        }
    }

    fun runMultiBatch(withText: Boolean) {
        if (activeJob?.isActive == true || multiQueue.isEmpty()) return
        val regionsSnapshot = multiQueue
        val bmp = baseBitmap
        val beforeLayers = layers
        val beforeSel = selectedLayerId

        activeJob = scope.launch {
            busyMessage = if (withText) "Membersihkan & mengisi ${regionsSnapshot.size} balon..." else "Membersihkan ${regionsSnapshot.size} balon..."
            try {
                val rgbaBuf = withContext(Dispatchers.Default) { RgbaBuffer.fromBitmap(bmp) }
                val direct = withContext(Dispatchers.Default) { rgbaBuf.toDirectByteBuffer() }

                val outcome = MultiRegionManager.executeBatchWithRollback(
                    regions = regionsSnapshot,
                    pageW = bmp.width,
                    pageH = bmp.height,
                    beforeLayers = beforeLayers,
                    scriptRemaining = scriptQueue.remainingLines,
                    withText = withText,
                    settings = multiSettings,
                    styleStore = styleStore,
                    measurer = measurer,
                    runNativeBatchClean = { jobs ->
                        engine.batchClean(direct, bmp.width, bmp.height, jobs)
                    },
                    onRollback = { /* direct tidak ditulis balik ke bmp saat gagal/batal */ }
                )

                when (outcome) {
                    is BatchProcessOutcome.Failure -> {
                        showToast(outcome.message)
                        if (withText && scriptQueue.remainingCount < regionsSnapshot.size) {
                            showScriptSheet = true
                        }
                    }
                    is BatchProcessOutcome.Success -> {
                        val dirtyRoi = outcome.dirtyRoi
                        val capturedBefore = dirtyRoi?.let { roi ->
                            withContext(Dispatchers.IO) { activeUndoManager.captureBeforeRaster(bmp, roi) }
                        }
                        if (dirtyRoi != null) {
                            withContext(Dispatchers.Default) {
                                rgbaBuf.copyFromDirectByteBuffer(direct)
                                val argb = RgbaBuffer.straightRgbaToArgbInts(rgbaBuf.bytes)
                                bmp.setPixels(argb, 0, bmp.width, 0, 0, bmp.width, bmp.height)
                            }
                            bitmapRevision++
                        }
                        if (capturedBefore != null) {
                            withContext(Dispatchers.IO) {
                                activeUndoManager.commitRasterChange(
                                    imageAfter = bmp,
                                    capturedBefore = capturedBefore,
                                    beforeLayers = beforeLayers,
                                    beforeSelectedId = beforeSel,
                                    afterLayers = outcome.nextLayers,
                                    afterSelectedId = outcome.nextSelectedId
                                )
                            }
                        } else {
                            activeUndoManager.recordLayerChange(
                                beforeLayers,
                                beforeSel,
                                outcome.nextLayers,
                                outcome.nextSelectedId
                            )
                        }
                        layers = outcome.nextLayers
                        selectedLayerId = outcome.nextSelectedId
                        if (withText && outcome.consumedScriptLines > 0) {
                            scriptQueue = scriptQueue.advanceBy(outcome.consumedScriptLines)
                        }
                        multiQueue = emptyList()
                        activeTool = EditorTool.SELECT
                        undoVersion++
                        showToast(
                            if (withText) "${outcome.consumedScriptLines} balon diisi naskah."
                            else "${outcome.cleanedCount} balon dibersihkan."
                        )
                    }
                }
            } finally {
                busyMessage = null
                activeJob = null
            }
        }
    }

    fun reflowAllPageBalloons() {
        val before = layers
        val (updated, count) = MultiRegionManager.reflowPageBalloons(before, measurer)
        if (count == 0) {
            showToast("Belum ada layer teks yang terikat pada balon di halaman ini.")
            return
        }
        activeUndoManager.recordLayerChange(before, selectedLayerId, updated, selectedLayerId)
        layers = updated
        undoVersion++
        showToast("$count layer balon dirapikan ulang.")
    }

    // --- Fase 3B: Smart Repair, Auto Ink, Kuas ---

    fun runHarvestRepair(box: HarvestBox) {
        if (activeJob?.isActive == true) return
        val bmp = baseBitmap
        val roiRes = RepairMaskHelper.computeHarvestRoi(box, bmp.width, bmp.height)
        when (roiRes) {
            is HarvestRoiResult.Empty -> {
                clearRepairMask()
                showToast("Area seleksi terlalu kecil.")
            }
            is HarvestRoiResult.TooLarge -> {
                clearRepairMask()
                showToast("Area seleksi terlalu besar (> 1,9 MP). Bagi menjadi beberapa bagian lebih kecil.")
            }
            is HarvestRoiResult.Valid -> {
                val roi = roiRes.roi
                val opts = repairSettings
                activeJob = scope.launch {
                    busyMessage = "Memulihkan area (${repairMethodLabel(opts.method)})..."
                    try {
                        val beforeCrop = withContext(Dispatchers.Default) { CanvasPaintOps.copyRoiBitmap(bmp, roi) }
                        val maskCrop = withContext(Dispatchers.Default) { CanvasPaintOps.copyRoiBitmap(maskBitmap, roi) }
                        val roiBuf = withContext(Dispatchers.Default) { RgbaBuffer.fromBitmap(beforeCrop) }
                        val maskBuf = withContext(Dispatchers.Default) { RgbaBuffer.fromBitmap(maskCrop) }
                        maskCrop.recycle()

                        val roiDirect = withContext(Dispatchers.Default) { roiBuf.toDirectByteBuffer() }
                        val maskDirect = withContext(Dispatchers.Default) { maskBuf.toDirectByteBuffer() }

                        val res = engine.repairRoi(
                            roiDirect = roiDirect,
                            maskDirect = maskDirect,
                            roiW = roi.w,
                            roiH = roi.h,
                            mode = opts.mode,
                            method = opts.method,
                            threshold = opts.threshold,
                            spread = opts.spread,
                            seal = opts.seal,
                            refCanvasW = bmp.width
                        )

                        when (res) {
                            is EngineResult.Failure -> {
                                beforeCrop.recycle()
                                if (res.code == NativeStatus.ERR_CANCELLED) showToast("Pemulihan dibatalkan.")
                                else showToast(res.message)
                            }
                            is EngineResult.Success -> {
                                val repairedPx = res.data.repairedPixels
                                clearRepairMask()
                                if (repairedPx <= 0) {
                                    beforeCrop.recycle()
                                    showToast("Tidak ada area target terdeteksi. Coba mode Seluruh sapuan.")
                                } else {
                                    val capturedBefore = withContext(Dispatchers.IO) {
                                        activeUndoManager.captureBeforeRaster(bmp, roi)
                                    }
                                    withContext(Dispatchers.Default) {
                                        roiBuf.copyFromDirectByteBuffer(roiDirect)
                                        val argb = RgbaBuffer.straightRgbaToArgbInts(roiBuf.bytes)
                                        bmp.setPixels(argb, 0, roi.w, roi.x, roi.y, roi.w, roi.h)
                                    }
                                    if (capturedBefore != null) {
                                        withContext(Dispatchers.IO) {
                                            activeUndoManager.commitRasterChange(
                                                imageAfter = bmp,
                                                capturedBefore = capturedBefore,
                                                beforeLayers = layers,
                                                beforeSelectedId = selectedLayerId,
                                                afterLayers = layers,
                                                afterSelectedId = selectedLayerId
                                            )
                                        }
                                    }
                                    lastRepairSnapshot?.recycle()
                                    lastRepairSnapshot = LastRepairSnapshot(roi, beforeCrop)
                                    bitmapRevision++
                                    undoVersion++
                                    showToast("Pemulihan selesai ($repairedPx px).")
                                }
                            }
                        }
                    } finally {
                        busyMessage = null
                        activeJob = null
                    }
                }
            }
        }
    }

    fun handleAutoInkTap(ix: Double, iy: Double) {
        if (activeJob?.isActive == true) return
        activeJob = scope.launch {
            busyMessage = "Mendeteksi mask tinta (Auto Ink)..."
            try {
                val bmp = baseBitmap
                val pageBuf = withContext(Dispatchers.Default) { RgbaBuffer.fromBitmap(bmp) }
                val direct = withContext(Dispatchers.Default) { pageBuf.toDirectByteBuffer() }
                val res = engine.extractAutoInk(
                    pageDirect = direct,
                    width = bmp.width,
                    height = bmp.height,
                    tapX = ix,
                    tapY = iy,
                    tolerance = 32,
                    seal = 0,
                    margin = 20
                )
                when (res) {
                    is EngineResult.Failure -> if (res.code != NativeStatus.ERR_CANCELLED) showToast(res.message)
                    is EngineResult.Success -> {
                        val out = res.data
                        val roi = out.info.roi
                        val maskDirect = out.maskRgbaDirect
                        if (!out.info.found || roi == null || maskDirect == null || out.info.inkPixels == 0) {
                            showToast("Tinta balon tidak terdeteksi di titik tersebut.")
                        } else {
                            val bytes = ByteArray(maskDirect.remaining())
                            maskDirect.get(bytes)
                            withContext(Dispatchers.Default) {
                                CanvasPaintOps.overlayAutoInkMask(maskBitmap, roi, bytes)
                            }
                            val b = out.info.inkBounds ?: roi
                            val box = HarvestBox(b.x.toDouble(), b.y.toDouble(), (b.x + b.w).toDouble(), (b.y + b.h).toDouble())
                            pendingRepairBox = pendingRepairBox?.merge(box) ?: box
                            maskRevision++
                            showToast("Auto Ink: ${out.info.inkPixels} px ditandai. Tekan Terapkan.")
                        }
                    }
                }
            } finally {
                busyMessage = null
                activeJob = null
            }
        }
    }

    fun handleBrushStrokeFinished(points: List<Pair<Float, Float>>) {
        if (points.isEmpty() || activeJob?.isActive == true) return
        val bmp = baseBitmap
        val opts = brushSettings
        val blurPad = if (opts.mode == BrushMode.PAINT) ceil(opts.size * 0.4f).toInt() + 4 else 4
        val dirtyRoi = RepairMaskHelper.strokeDirtyRoi(points, opts.size / 2f, blurPad, bmp.width, bmp.height) ?: return

        scope.launch {
            val capturedBefore = withContext(Dispatchers.IO) { activeUndoManager.captureBeforeRaster(bmp, dirtyRoi) }
            withContext(Dispatchers.Default) {
                if (opts.mode == BrushMode.PAINT) {
                    CanvasPaintOps.paintSolidStroke(bmp, points, opts)
                } else {
                    val src = cloneSource ?: return@withContext
                    val snap = bmp.copy(Bitmap.Config.ARGB_8888, false)
                    try {
                        CanvasPaintOps.paintCloneStroke(bmp, snap, points, src.first, src.second, opts)
                    } finally {
                        snap.recycle()
                    }
                }
            }
            if (capturedBefore != null) {
                withContext(Dispatchers.IO) {
                    activeUndoManager.commitRasterChange(
                        imageAfter = bmp,
                        capturedBefore = capturedBefore,
                        beforeLayers = layers,
                        beforeSelectedId = selectedLayerId,
                        afterLayers = layers,
                        afterSelectedId = selectedLayerId
                    )
                }
            }
            bitmapRevision++
            undoVersion++
        }
    }

    // --- Launchers: Photo Picker, Font, Naskah, Gaya JSON Export/Import ---

    val imagePicker = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.PickVisualMedia()
    ) { uri: Uri? ->
        val addAsNewPage = pendingAddPageFromGallery
        pendingAddPageFromGallery = false
        if (uri == null) return@rememberLauncherForActivityResult
        activeJob?.cancel()
        activeJob = scope.launch {
            busyMessage = "Memuat gambar..."
            val decoded = withContext(Dispatchers.IO) {
                runCatching {
                    val bounds = BitmapFactory.Options().apply { inJustDecodeBounds = true }
                    context.contentResolver.openInputStream(uri)?.use { BitmapFactory.decodeStream(it, null, bounds) }
                    val totalPx = bounds.outWidth.toLong() * bounds.outHeight.toLong()
                    var sample = 1
                    while (totalPx / (sample.toLong() * sample.toLong()) > ArchitectureContracts.MAX_PAGE_PIXELS) {
                        sample *= 2
                    }
                    val opts = BitmapFactory.Options().apply {
                        inSampleSize = sample
                        inPreferredConfig = Bitmap.Config.ARGB_8888
                        inMutable = true
                    }
                    val raw = context.contentResolver.openInputStream(uri)?.use { BitmapFactory.decodeStream(it, null, opts) }
                        ?: return@runCatching null
                    if (raw.config == Bitmap.Config.ARGB_8888 && raw.isMutable) raw
                    else raw.copy(Bitmap.Config.ARGB_8888, true).also { raw.recycle() }
                }.getOrNull()
            }
            busyMessage = null
            activeJob = null
            if (decoded != null) {
                val rec = withContext(Dispatchers.IO) {
                    pageManager.syncActiveState(layers, selectedLayerId, multiQueue)
                    if (addAsNewPage) {
                        pageManager.addPage("Halaman ${pageManager.pageCount + 1}", decoded)
                    } else {
                        pageManager.initWithFirstPage("Halaman 1", decoded)
                    }
                }
                bindActivePage(rec)
                showToast("Gambar dimuat (${decoded.width}×${decoded.height}).")
            } else {
                showToast("Gagal membuka gambar. Pilih format PNG/JPG/WebP yang valid.")
            }
        }
    }

    val fontPicker = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.OpenDocument()
    ) { uri: Uri? ->
        if (uri == null) return@rememberLauncherForActivityResult
        scope.launch {
            val imported = withContext(Dispatchers.IO) {
                runCatching {
                    var name = "CustomFont.ttf"
                    context.contentResolver.query(uri, arrayOf(OpenableColumns.DISPLAY_NAME), null, null, null)?.use { c ->
                        if (c.moveToFirst()) name = c.getString(0) ?: name
                    }
                    val bytes = context.contentResolver.openInputStream(uri)?.use { it.readBytes() }
                        ?: error("Berkas font kosong")
                    fontManager.importFont(name, bytes).getOrThrow()
                }
            }
            imported.onSuccess { family ->
                availableFonts = fontManager.availableFamilies()
                val sel = layers.firstOrNull { it.id == selectedLayerId }
                if (sel != null) {
                    applyLayerEdit(TypesetEngine.reflow(sel.copy(fontFamily = family, rows = null), measurer))
                }
                showToast("Font \"$family\" berhasil diimpor.")
            }.onFailure {
                showToast("Berkas bukan font TTF/OTF yang valid.")
            }
        }
    }

    val scriptPicker = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.OpenDocument()
    ) { uri: Uri? ->
        if (uri == null) return@rememberLauncherForActivityResult
        scope.launch {
            val res = withContext(Dispatchers.IO) {
                runCatching {
                    var name: String? = null
                    context.contentResolver.query(uri, arrayOf(OpenableColumns.DISPLAY_NAME), null, null, null)?.use { c ->
                        if (c.moveToFirst()) name = c.getString(0)
                    }
                    val text = context.contentResolver.openInputStream(uri)?.bufferedReader()?.use { it.readText() }
                        ?: error("Berkas naskah kosong")
                    val fmt = ScriptParser.detectFormat(name, text)
                    ScriptParser.parseToCanonicalLines(text, fmt)
                }
            }
            res.onSuccess { lines ->
                if (lines.isEmpty()) {
                    showToast("Tidak ada baris dialog ditemukan pada berkas tersebut.")
                } else {
                    scriptQueue = ScriptQueueState(lines = scriptQueue.lines + lines, activeIndex = scriptQueue.safeIndex)
                    showToast("${lines.size} baris naskah diimpor.")
                }
            }.onFailure {
                showToast("Gagal membaca berkas naskah.")
            }
        }
    }

    val stylesImportPicker = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.OpenDocument()
    ) { uri: Uri? ->
        if (uri == null) return@rememberLauncherForActivityResult
        scope.launch {
            val res = withContext(Dispatchers.IO) {
                runCatching {
                    val text = context.contentResolver.openInputStream(uri)?.bufferedReader()?.use { it.readText() }
                        ?: error("Berkas kosong")
                    styleStore.importJson(text).getOrThrow()
                }
            }
            res.onSuccess { count ->
                styleStoreRevision++
                showToast("$count gaya balon berhasil diimpor.")
            }.onFailure { err ->
                showToast(err.message ?: "Gunakan berkas JSON hasil Ekspor Gaya Inkora.")
            }
        }
    }

    val stylesExportLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.CreateDocument("application/json")
    ) { uri: Uri? ->
        if (uri == null) return@rememberLauncherForActivityResult
        scope.launch {
            val ok = withContext(Dispatchers.IO) {
                runCatching {
                    context.contentResolver.openOutputStream(uri)?.bufferedWriter()?.use {
                        it.write(styleStore.exportJson())
                    } ?: error("Tidak dapat menulis berkas")
                }.isSuccess
            }
            showToast(if (ok) "Gaya balon diekspor ke Inkora-Gaya.json." else "Gagal mengekspor gaya balon.")
        }
    }

    // Impor Multi-Gambar (PickMultipleVisualMedia) + decode aman OOM + offload halaman non-aktif
    val multiImagePicker = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.PickMultipleVisualMedia(maxItems = 30)
    ) { uris: List<Uri> ->
        if (uris.isEmpty()) return@rememberLauncherForActivityResult
        activeJob?.cancel()
        activeJob = scope.launch {
            var added = 0
            var failed = 0
            var downsampledCount = 0
            try {
                pageManager.syncActiveState(layers, selectedLayerId, multiQueue)
                var latestRec = currentPageRec
                uris.forEachIndexed { idx, uri ->
                    busyMessage = "Mengimpor gambar ${idx + 1}/${uris.size}..."
                    val decoded = ExportManager.decodeUriSafely(context, uri)
                    decoded.onSuccess { res ->
                        if (res.downsampledFactor > 1) downsampledCount++
                        latestRec = withContext(Dispatchers.IO) {
                            pageManager.addPage("Halaman ${pageManager.pageCount + 1}", res.bitmap)
                        }
                        added++
                    }.onFailure { failed++ }
                }
                if (added > 0) {
                    bindActivePage(latestRec)
                    val note = buildString {
                        append("$added halaman ditambahkan.")
                        if (downsampledCount > 0) append(" ($downsampledCount gambar super besar disesuaikan otomatis agar aman RAM)")
                        if (failed > 0) append(" $failed gagal.")
                    }
                    showToast(note)
                } else {
                    showToast("Gagal mengimpor gambar yang dipilih.")
                }
            } finally {
                busyMessage = null
                activeJob = null
            }
        }
    }

    // Simpan proyek .inkora streaming
    val projectSaveLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.CreateDocument("application/octet-stream")
    ) { uri: Uri? ->
        if (uri == null) return@rememberLauncherForActivityResult
        activeJob?.cancel()
        activeJob = scope.launch {
            busyMessage = "Menyimpan proyek .inkora..."
            try {
                pageManager.syncActiveState(layers, selectedLayerId, multiQueue)
                val saved = withContext(Dispatchers.IO) {
                    val records = pageManager.allPages()
                    val pageSnaps = records.mapIndexed { idx, rec ->
                        val pngFile = pageManager.ensurePagePngFile(idx)
                        ProjectPageSnapshot(
                            title = rec.title,
                            width = rec.width,
                            height = rec.height,
                            imageFile = pngFile,
                            layers = rec.layers,
                            multiQueue = rec.multiQueue
                        )
                    }
                    val snapshot = ProjectSnapshot(
                        title = projectTitle.ifBlank { "Proyek Inkora" },
                        activePageIndex = pageManager.activeIndex,
                        scriptQueue = scriptQueue,
                        pages = pageSnaps
                    )
                    context.contentResolver.openOutputStream(uri)?.use { out ->
                        ProjectStorage.writeProjectStreaming(snapshot, out)
                    } ?: Result.failure(IllegalStateException("Tidak dapat menulis berkas proyek."))
                }
                saved.onSuccess {
                    hasUnsavedChanges = false
                    showToast("Proyek \"${projectTitle}\" tersimpan.")
                }.onFailure { err ->
                    showToast("Gagal menyimpan proyek: ${err.message ?: "kesalahan I/O"}")
                }
            } finally {
                busyMessage = null
                activeJob = null
            }
        }
    }

    // Buka proyek .inkora streaming (bebas OOM untuk proyek web dengan Base64 besar)
    val projectOpenLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.OpenDocument()
    ) { uri: Uri? ->
        if (uri == null) return@rememberLauncherForActivityResult
        activeJob?.cancel()
        activeJob = scope.launch {
            busyMessage = "Membuka proyek .inkora..."
            try {
                val loaded = withContext(Dispatchers.IO) {
                    val tmpDir = File(context.cacheDir, "inkora_project_tmp")
                    context.contentResolver.openInputStream(uri)?.use { input ->
                        ProjectStorage.readProjectStreaming(input, tmpDir)
                    } ?: Result.failure(IllegalStateException("Tidak dapat membuka berkas proyek."))
                }
                loaded.onSuccess { data ->
                    val activeRec = withContext(Dispatchers.IO) {
                        pageManager.loadLoadedPages(data.pages, data.activePageIndex)
                    }
                    projectTitle = data.title
                    scriptQueue = data.scriptQueue
                    bindActivePage(activeRec)
                    hasUnsavedChanges = false
                    showToast("Proyek \"${data.title}\" dimuat (${data.pages.size} halaman).")
                }.onFailure { err ->
                    showToast(err.message ?: "Berkas proyek .inkora rusak atau tidak valid.")
                }
            } finally {
                busyMessage = null
                activeJob = null
            }
        }
    }

    // Fallback ekspor CreateDocument untuk Android 8–9 (API 26–28)
    val legacyExportLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.CreateDocument("*/*")
    ) { uri: Uri? ->
        val req = pendingLegacyExport
        pendingLegacyExport = null
        if (uri == null || req == null) return@rememberLauncherForActivityResult
        activeJob?.cancel()
        activeJob = scope.launch {
            busyMessage = "Mengekspor ${req.first.labelId}..."
            try {
                val (bmp, shouldRecycle) = ExportManager.compositePage(baseBitmap, layers, req.first, textRenderer)
                try {
                    val res = ExportManager.writeToDocumentUri(context, uri, bmp, req.first, req.second)
                    res.onSuccess { showToast("Berhasil diekspor (${req.first.extension.uppercase()}).") }
                        .onFailure { showToast(it.message ?: "Gagal mengekspor gambar.") }
                } finally {
                    if (shouldRecycle && !bmp.isRecycled) bmp.recycle()
                }
            } finally {
                busyMessage = null
                activeJob = null
            }
        }
    }

    fun runExportToGallery(mode: ExportMode, quality: Int, allPages: Boolean) {
        if (activeJob?.isActive == true) return
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.Q) {
            pendingLegacyExport = mode to quality
            val fileName = ExportAndDecodeSafety.buildExportFileName(projectTitle, pageIndex, pageCount, mode)
            legacyExportLauncher.launch(fileName)
            return
        }
        activeJob = scope.launch {
            try {
                pageManager.syncActiveState(layers, selectedLayerId, multiQueue)
                if (!allPages || pageManager.pageCount <= 1) {
                    busyMessage = "Mengekspor ${mode.labelId}..."
                    val fileName = ExportAndDecodeSafety.buildExportFileName(projectTitle, pageIndex, pageCount, mode)
                    val (bmp, shouldRecycle) = ExportManager.compositePage(baseBitmap, layers, mode, textRenderer)
                    try {
                        val res = ExportManager.saveToMediaStore(context, bmp, fileName, mode, quality)
                        res.onSuccess { showToast("Tersimpan ke Galeri (Pictures/Inkora/$fileName).") }
                            .onFailure { showToast(it.message ?: "Gagal menyimpan ke Galeri.") }
                    } finally {
                        if (shouldRecycle && !bmp.isRecycled) bmp.recycle()
                    }
                } else {
                    val records = pageManager.allPages()
                    var okCount = 0
                    for (idx in records.indices) {
                        busyMessage = "Mengekspor halaman ${idx + 1}/${records.size}..."
                        val rec = records[idx]
                        val wasLoaded = rec.activeBitmap != null && !rec.activeBitmap!!.isRecycled
                        val pageBmp = withContext(Dispatchers.IO) { rec.ensureLoadedBitmap() }
                        val (comp, shouldRecycle) = ExportManager.compositePage(pageBmp, rec.layers, mode, textRenderer)
                        try {
                            val fileName = ExportAndDecodeSafety.buildExportFileName(projectTitle, idx, records.size, mode)
                            val res = ExportManager.saveToMediaStore(context, comp, fileName, mode, quality)
                            if (res.isSuccess) okCount++
                        } finally {
                            if (shouldRecycle && !comp.isRecycled) comp.recycle()
                            if (!wasLoaded && idx != pageManager.activeIndex) {
                                rec.activeBitmap?.recycle()
                                rec.activeBitmap = null
                            }
                        }
                    }
                    showToast("$okCount dari ${records.size} halaman tersimpan ke Pictures/Inkora.")
                }
            } finally {
                busyMessage = null
                activeJob = null
            }
        }
    }

    fun runShareCurrentPage(mode: ExportMode, quality: Int) {
        if (activeJob?.isActive == true) return
        activeJob = scope.launch {
            busyMessage = "Menyiapkan berkas untuk dibagikan..."
            try {
                val fileName = ExportAndDecodeSafety.buildExportFileName(projectTitle, pageIndex, pageCount, mode)
                val (bmp, shouldRecycle) = ExportManager.compositePage(baseBitmap, layers, mode, textRenderer)
                try {
                    val intentRes = ExportManager.createShareIntent(context, bmp, fileName, mode, quality)
                    intentRes.onSuccess { chooser -> context.startActivity(chooser) }
                        .onFailure { showToast(it.message ?: "Gagal membuka Sharesheet.") }
                } finally {
                    if (shouldRecycle && !bmp.isRecycled) bmp.recycle()
                }
            } finally {
                busyMessage = null
                activeJob = null
            }
        }
    }

    fun confirmIfUnsaved(message: String, action: () -> Unit) {
        if (!hasUnsavedChanges) {
            action()
        } else {
            pendingConfirmMessage = message
            pendingConfirmAction = action
        }
    }

    // --- Fase 3A: Alat Bersih (kini juga mendukung Gaya Utama otomatis dari BubbleStyleStore!) ---

    fun handleCleanTap(ix: Double, iy: Double) {
        if (activeJob?.isActive == true) return
        activeJob = scope.launch {
            busyMessage = if (cleanMode == BubbleCleanMode.SMART_REPAIR) "Smart Repair balon..." else "Membersihkan balon..."
            try {
                val bmp = baseBitmap
                val rgbaBuf = withContext(Dispatchers.Default) { RgbaBuffer.fromBitmap(bmp) }
                val direct = withContext(Dispatchers.Default) { rgbaBuf.toDirectByteBuffer() }

                val res = engine.detectAndCleanBubble(
                    pageDirect = direct,
                    width = bmp.width,
                    height = bmp.height,
                    tapX = ix,
                    tapY = iy,
                    tolerance = 32,
                    seal = 0,
                    cleanMode = cleanMode,
                    repairMethod = RepairMethod.AUTO
                )

                when (res) {
                    is EngineResult.Failure -> {
                        if (res.code != NativeStatus.ERR_CANCELLED) showToast(res.message)
                        else showToast("Pembersihan dibatalkan.")
                    }
                    is EngineResult.Success -> {
                        val data = res.data
                        val meta = data.metadata
                        if (!data.found || meta == null) {
                            showToast("Balon tidak terdeteksi di titik tersebut.")
                        } else {
                            val beforeLayers = layers
                            val beforeSel = selectedLayerId
                            val region = QueuedRegion.fromMetadata(meta, seedX = ix, seedY = iy)
                            val area = region.toBubbleArea()
                            val capturedBefore = data.dirtyRoi?.let { roi ->
                                withContext(Dispatchers.IO) { activeUndoManager.captureBeforeRaster(bmp, roi) }
                            }

                            if (data.dirtyRoi != null) {
                                withContext(Dispatchers.Default) {
                                    rgbaBuf.copyFromDirectByteBuffer(direct)
                                    val argb = RgbaBuffer.straightRgbaToArgbInts(rgbaBuf.bytes)
                                    bmp.setPixels(argb, 0, bmp.width, 0, 0, bmp.width, bmp.height)
                                }
                                bitmapRevision++
                            }

                            val nextLayers = if (cleanOnInsert) {
                                beforeLayers.filterNot { area.containsApprox(it.x, it.y) }
                            } else {
                                beforeLayers
                            }
                            val nextSel = beforeSel?.takeIf { id -> nextLayers.any { it.id == id } }

                            if (capturedBefore != null) {
                                withContext(Dispatchers.IO) {
                                    activeUndoManager.commitRasterChange(
                                        imageAfter = bmp,
                                        capturedBefore = capturedBefore,
                                        beforeLayers = beforeLayers,
                                        beforeSelectedId = beforeSel,
                                        afterLayers = nextLayers,
                                        afterSelectedId = nextSel
                                    )
                                }
                            } else if (nextLayers != beforeLayers) {
                                activeUndoManager.recordLayerChange(beforeLayers, beforeSel, nextLayers, nextSel)
                            }
                            layers = nextLayers
                            selectedLayerId = nextSel
                            undoVersion++
                            showToast("Balon ${meta.kind.jsName} dibersihkan.")
                        }
                    }
                }
            } finally {
                busyMessage = null
                activeJob = null
            }
        }
    }

    /**
     * **Auto Bersihkan** (1 ketuk untuk satu halaman):
     * `scanBalloons` → filter cakupan (`Hanya Balon` / `Semua`) → `batchClean` dalam 1 panggilan JNI
     * tanpa menambahkan layer teks baru, tercatat sebagai 1 langkah Undo, dan hasil region disimpan ke `multiQueue`.
     */
    fun runAutoCleanPage() {
        if (activeJob?.isActive == true) return
        val scopeMode = autoCleanScope
        val bmp = baseBitmap
        val beforeLayers = layers
        val beforeSel = selectedLayerId

        activeJob = scope.launch {
            busyMessage = "Memindai halaman (${scopeMode.labelId})..."
            try {
                val rgbaBuf = withContext(Dispatchers.Default) { RgbaBuffer.fromBitmap(bmp) }
                val direct = withContext(Dispatchers.Default) { rgbaBuf.toDirectByteBuffer() }

                val scanRes = engine.scanBalloons(
                    pageDirect = direct,
                    width = bmp.width,
                    height = bmp.height,
                    boxX = 0.0,
                    boxY = 0.0,
                    boxW = bmp.width.toDouble(),
                    boxH = bmp.height.toDouble(),
                    tolerance = multiSettings.tolerance,
                    rtl = multiSettings.rtl
                )
                when (scanRes) {
                    is EngineResult.Failure -> {
                        if (scanRes.code == NativeStatus.ERR_CANCELLED) showToast("Auto Bersihkan dibatalkan.")
                        else showToast(scanRes.message)
                        return@launch
                    }
                    is EngineResult.Success -> {
                        val allScanned = MultiRegionManager.sortReadingOrder(
                            scanRes.data.items.map { QueuedRegion.fromMetadata(it) },
                            multiSettings.rtl
                        )
                        val filtered = MultiRegionManager.filterAutoCleanScope(allScanned, scopeMode)
                        if (filtered.isEmpty()) {
                            showToast("Tidak ada area yang cocok (${scopeMode.labelId}) di halaman ini.")
                            return@launch
                        }

                        busyMessage = "Membersihkan ${filtered.size} area (${scopeMode.labelId})..."
                        val jobs = filtered.map { it.toBatchJob(multiSettings.tolerance) }
                        val cleanRes = engine.batchClean(direct, bmp.width, bmp.height, jobs)
                        when (cleanRes) {
                            is EngineResult.Failure -> {
                                if (cleanRes.code == NativeStatus.ERR_CANCELLED) showToast("Auto Bersihkan dibatalkan.")
                                else showToast(cleanRes.message)
                                return@launch
                            }
                            is EngineResult.Success -> {
                                val dirtyRoi = cleanRes.data.dirtyRoi
                                val capturedBefore = dirtyRoi?.let { roi ->
                                    withContext(Dispatchers.IO) { activeUndoManager.captureBeforeRaster(bmp, roi) }
                                }
                                if (dirtyRoi != null) {
                                    withContext(Dispatchers.Default) {
                                        rgbaBuf.copyFromDirectByteBuffer(direct)
                                        val argb = RgbaBuffer.straightRgbaToArgbInts(rgbaBuf.bytes)
                                        bmp.setPixels(argb, 0, bmp.width, 0, 0, bmp.width, bmp.height)
                                    }
                                    bitmapRevision++
                                }

                                val nextLayers = if (cleanOnInsert) {
                                    val areas = filtered.map { it.toBubbleArea() }
                                    beforeLayers.filterNot { l -> areas.any { it.containsApprox(l.x, l.y) } }
                                } else {
                                    beforeLayers
                                }
                                val nextSel = beforeSel?.takeIf { id -> nextLayers.any { it.id == id } }

                                if (capturedBefore != null) {
                                    withContext(Dispatchers.IO) {
                                        activeUndoManager.commitRasterChange(
                                            imageAfter = bmp,
                                            capturedBefore = capturedBefore,
                                            beforeLayers = beforeLayers,
                                            beforeSelectedId = beforeSel,
                                            afterLayers = nextLayers,
                                            afterSelectedId = nextSel
                                        )
                                    }
                                } else if (nextLayers != beforeLayers) {
                                    activeUndoManager.recordLayerChange(beforeLayers, beforeSel, nextLayers, nextSel)
                                }

                                layers = nextLayers
                                selectedLayerId = nextSel
                                // Simpan seluruh hasil deteksi ke antrean Multi agar bisa langsung lanjut Auto Isi tanpa scan ulang
                                multiQueue = allScanned
                                undoVersion++
                                showToast("Auto Bersihkan selesai: ${filtered.size} area dibersihkan.")
                            }
                        }
                    }
                }
            } finally {
                busyMessage = null
                activeJob = null
            }
        }
    }

    /**
     * **Auto Isi** dari antrean `Naskah` bertanda (`-`, `[`, `<`, `**`, `//`):
     * memindai halaman otomatis jika `multiQueue` kosong, mencocokkan deterministik tanpa menggeser urutan `-`
     * untuk `<` dan `**`, opsional membersihkan region sekaligus, lalu mencatat 1 langkah Undo.
     */
    fun runAutoFillFromScript() {
        if (activeJob?.isActive == true) return
        val remainingEntries = scriptQueue.remainingEntries
        if (remainingEntries.isEmpty()) {
            showToast("Belum ada baris naskah tersisa untuk diisi.")
            return
        }
        val bmp = baseBitmap
        val beforeLayers = layers
        val beforeSel = selectedLayerId
        val shouldClean = autoFillCleanToo
        val matchSmall = matchSmallToRemaining

        activeJob = scope.launch {
            try {
                val rgbaBuf = withContext(Dispatchers.Default) { RgbaBuffer.fromBitmap(bmp) }
                val direct = withContext(Dispatchers.Default) { rgbaBuf.toDirectByteBuffer() }

                var targetRegions = multiQueue
                if (targetRegions.isEmpty()) {
                    busyMessage = "Memindai halaman untuk Auto Isi..."
                    val scanRes = engine.scanBalloons(
                        pageDirect = direct,
                        width = bmp.width,
                        height = bmp.height,
                        boxX = 0.0,
                        boxY = 0.0,
                        boxW = bmp.width.toDouble(),
                        boxH = bmp.height.toDouble(),
                        tolerance = multiSettings.tolerance,
                        rtl = multiSettings.rtl
                    )
                    when (scanRes) {
                        is EngineResult.Failure -> {
                            if (scanRes.code == NativeStatus.ERR_CANCELLED) showToast("Auto Isi dibatalkan.")
                            else showToast(scanRes.message)
                            return@launch
                        }
                        is EngineResult.Success -> {
                            targetRegions = MultiRegionManager.sortReadingOrder(
                                scanRes.data.items.map { QueuedRegion.fromMetadata(it) },
                                multiSettings.rtl
                            )
                            multiQueue = targetRegions
                        }
                    }
                }

                val plan = MultiRegionManager.planAutoFill(
                    regions = targetRegions,
                    entries = remainingEntries,
                    rtl = multiSettings.rtl,
                    matchSmallToRemainingBalloons = matchSmall
                )

                if (plan.assignments.isEmpty() && plan.manualPending.isEmpty()) {
                    showToast("Tidak ada region cocok untuk naskah tersisa. Pindai atau tambah Area manual.")
                    return@launch
                }

                var dirtyRoi: id.impura.inkora.nativebridge.RoiRectDto? = null
                var capturedBefore: Pair<id.impura.inkora.editor.RoiPatch, java.io.File>? = null
                if (shouldClean && plan.assignments.isNotEmpty()) {
                    busyMessage = "Membersihkan & mengisi ${plan.assignments.size} area..."
                    val jobs = plan.assignments.map { it.region.toBatchJob(multiSettings.tolerance) }
                    val cleanRes = engine.batchClean(direct, bmp.width, bmp.height, jobs)
                    when (cleanRes) {
                        is EngineResult.Failure -> {
                            if (cleanRes.code == NativeStatus.ERR_CANCELLED) showToast("Auto Isi dibatalkan.")
                            else showToast(cleanRes.message)
                            return@launch
                        }
                        is EngineResult.Success -> {
                            dirtyRoi = cleanRes.data.dirtyRoi
                            capturedBefore = dirtyRoi?.let { roi ->
                                withContext(Dispatchers.IO) { activeUndoManager.captureBeforeRaster(bmp, roi) }
                            }
                            if (dirtyRoi != null) {
                                withContext(Dispatchers.Default) {
                                    rgbaBuf.copyFromDirectByteBuffer(direct)
                                    val argb = RgbaBuffer.straightRgbaToArgbInts(rgbaBuf.bytes)
                                    bmp.setPixels(argb, 0, bmp.width, 0, 0, bmp.width, bmp.height)
                                }
                                bitmapRevision++
                            }
                        }
                    }
                } else {
                    busyMessage = "Menyusun ${plan.assignments.size} teks ke balon..."
                }

                val keptLayers = if (cleanOnInsert && plan.assignments.isNotEmpty()) {
                    val areas = plan.assignments.map { it.region.toBubbleArea() }
                    beforeLayers.filterNot { l -> areas.any { it.containsApprox(l.x, l.y) } }
                } else {
                    beforeLayers
                }

                val builtLayers = withContext(Dispatchers.Default) {
                    plan.assignments.map { assign ->
                        MultiRegionManager.buildLayerForRegion(
                            region = assign.region,
                            text = assign.entry.text,
                            styleStore = styleStore,
                            autoStyles = multiSettings.autoStyles,
                            autoFit = true,
                            measurer = measurer,
                            sizeScale = assign.sizeScale
                        )
                    }
                }

                val nextLayers = keptLayers + builtLayers
                val nextSel = builtLayers.lastOrNull()?.id ?: beforeSel

                if (capturedBefore != null) {
                    withContext(Dispatchers.IO) {
                        activeUndoManager.commitRasterChange(
                            imageAfter = bmp,
                            capturedBefore = capturedBefore,
                            beforeLayers = beforeLayers,
                            beforeSelectedId = beforeSel,
                            afterLayers = nextLayers,
                            afterSelectedId = nextSel
                        )
                    }
                } else if (builtLayers.isNotEmpty() || nextLayers != beforeLayers) {
                    activeUndoManager.recordLayerChange(beforeLayers, beforeSel, nextLayers, nextSel)
                }

                layers = nextLayers
                selectedLayerId = nextSel
                if (plan.consumedEntryCount > 0) {
                    scriptQueue = scriptQueue.advanceBy(plan.consumedEntryCount)
                }
                if (plan.manualPending.isNotEmpty()) {
                    manualScriptPending = manualScriptPending + plan.manualPending
                }
                undoVersion++
                val summary = buildString {
                    append("Auto Isi selesai: ${builtLayers.size} terpasang")
                    if (plan.manualPending.isNotEmpty()) {
                        append(", ${plan.manualPending.size} perlu dipasang manual")
                    }
                }
                showToast(summary)
            } finally {
                busyMessage = null
                activeJob = null
            }
        }
    }

    /** Pasang satu entri manual (`<` luar balon atau `**` teks kecil) ke tengah kanvas. */
    fun placeManualScriptEntry(item: ManualPendingScript) {
        val before = layers
        val beforeSel = selectedLayerId
        val bmp = baseBitmap
        val isSmall = item.entry.kind == ScriptEntryKind.SMALL
        val basePx = (bmp.width * 0.036).roundToInt().coerceIn(18, 44)
        val fontSize = if (isSmall) (basePx * MultiRegionManager.SMALL_TEXT_SCALE).roundToInt().coerceAtLeast(12) else basePx
        val newLayer = TextLayer(
            text = item.entry.text,
            x = bmp.width / 2.0,
            y = bmp.height / 2.0,
            w = (bmp.width * 0.42).coerceIn(120.0, 420.0),
            size = fontSize
        )
        val next = before + newLayer
        activeUndoManager.recordLayerChange(before, beforeSel, next, newLayer.id)
        layers = next
        selectedLayerId = newLayer.id
        activeTool = EditorTool.SELECT
        manualScriptPending = manualScriptPending.filterNot { it.id == item.id }
        undoVersion++
        showToast("Teks ${item.entry.displayBadge} dipasang. Geser ke posisi yang diinginkan.")
    }

    // Penanganan tombol Back rapi (termasuk keluar dari Pratinjau Layar Penuh)
    BackHandler(
        enabled = isFullscreenPreview ||
            pendingConfirmAction != null ||
            showExportSheet ||
            showProjectSheet ||
            colorPickerTarget != null ||
            showPropertiesSheet ||
            showRepairOptionsSheet ||
            showBrushOptionsSheet ||
            showMultiQueueSheet ||
            showScriptSheet ||
            showStylesSheet ||
            showPagesSheet ||
            activeTool == EditorTool.EYEDROPPER ||
            pendingRepairBox != null ||
            selectedLayerId != null ||
            activeTool != EditorTool.SELECT
    ) {
        when {
            isFullscreenPreview -> isFullscreenPreview = false
            pendingConfirmAction != null -> {
                pendingConfirmAction = null
                pendingConfirmMessage = null
            }
            showExportSheet -> showExportSheet = false
            showProjectSheet -> showProjectSheet = false
            colorPickerTarget != null -> colorPickerTarget = null
            showPropertiesSheet -> showPropertiesSheet = false
            showRepairOptionsSheet -> showRepairOptionsSheet = false
            showBrushOptionsSheet -> showBrushOptionsSheet = false
            showMultiQueueSheet -> showMultiQueueSheet = false
            showScriptSheet -> showScriptSheet = false
            showStylesSheet -> showStylesSheet = false
            showPagesSheet -> showPagesSheet = false
            activeTool == EditorTool.EYEDROPPER -> {
                activeTool = toolBeforeEyedropper
                eyedropperTarget = null
            }
            pendingRepairBox != null -> clearRepairMask()
            selectedLayerId != null -> selectedLayerId = null
            activeTool != EditorTool.SELECT -> activeTool = EditorTool.SELECT
        }
    }

    val selectedLayer = layers.firstOrNull { it.id == selectedLayerId }
    val canUndo = remember(undoVersion, currentPageRec) { activeUndoManager.canUndo }
    val canRedo = remember(undoVersion, currentPageRec) { activeUndoManager.canRedo }

    Scaffold(
        modifier = Modifier.fillMaxSize(),
        snackbarHost = {
            SnackbarHost(hostState = snackbarHostState) { data ->
                val msg = data.visuals.message
                val isError = msg.startsWith("Gagal", ignoreCase = true) ||
                    msg.contains("error", ignoreCase = true) ||
                    msg.contains("tidak valid", ignoreCase = true) ||
                    msg.contains("melebihi batas", ignoreCase = true)
                Surface(
                    color = Color(0xFF1B2336),
                    shape = RoundedCornerShape(12.dp),
                    shadowElevation = 6.dp,
                    border = if (isError) BorderStroke(1.5.dp, Color(0xFFFF6B81)) else null,
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(horizontal = 12.dp, vertical = 8.dp)
                ) {
                    Row(
                        modifier = Modifier.padding(horizontal = 14.dp, vertical = 10.dp),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(8.dp)
                    ) {
                        Text(
                            text = msg,
                            color = Color.White,
                            style = MaterialTheme.typography.bodyMedium,
                            maxLines = 3,
                            overflow = TextOverflow.Ellipsis,
                            modifier = Modifier.weight(1f)
                        )
                        val actionLabel = data.visuals.actionLabel
                        if (!actionLabel.isNullOrBlank()) {
                            TextButton(onClick = { data.performAction() }) {
                                Text(
                                    text = actionLabel,
                                    color = Color(0xFF8AB4FF),
                                    fontWeight = FontWeight.Bold
                                )
                            }
                        }
                    }
                }
            }
        },
        topBar = {
            if (!isFullscreenPreview) {
            Surface(tonalElevation = 2.dp, shadowElevation = 2.dp, color = Color.White) {
                Column(modifier = Modifier.fillMaxWidth().statusBarsPadding()) {
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(horizontal = 4.dp, vertical = 4.dp),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.SpaceBetween
                    ) {
                        Row(verticalAlignment = Alignment.CenterVertically) {
                            IconButton(
                                onClick = { showProjectSheet = true },
                                modifier = Modifier.size(36.dp)
                            ) {
                                Icon(Icons.Default.Folder, contentDescription = "Proyek .inkora", tint = InkoraBlue, modifier = Modifier.size(21.dp))
                            }
                            IconButton(
                                onClick = {
                                    pendingAddPageFromGallery = false
                                    imagePicker.launch(
                                        PickVisualMediaRequest(ActivityResultContracts.PickVisualMedia.ImageOnly)
                                    )
                                },
                                modifier = Modifier.size(34.dp)
                            ) {
                                Icon(Icons.Default.AddPhotoAlternate, contentDescription = "Impor gambar", modifier = Modifier.size(20.dp))
                            }
                            // Switcher Multi-Halaman ringkas
                            Row(
                                verticalAlignment = Alignment.CenterVertically,
                                modifier = Modifier
                                    .clip(RoundedCornerShape(16.dp))
                                    .background(InkoraShade)
                                    .padding(horizontal = 2.dp)
                            ) {
                                IconButton(
                                    enabled = pageIndex > 0 && busyMessage == null,
                                    onClick = {
                                        scope.launch {
                                            val rec = withContext(Dispatchers.IO) {
                                                pageManager.syncActiveState(layers, selectedLayerId, multiQueue)
                                                pageManager.switchTo(pageIndex - 1)
                                            }
                                            bindActivePage(rec)
                                        }
                                    },
                                    modifier = Modifier.size(26.dp)
                                ) {
                                    Icon(Icons.Default.ChevronLeft, contentDescription = "Halaman sebelumnya", modifier = Modifier.size(18.dp))
                                }
                                Row(
                                    verticalAlignment = Alignment.CenterVertically,
                                    modifier = Modifier
                                        .clickable { showPagesSheet = true }
                                        .padding(horizontal = 4.dp, vertical = 4.dp)
                                ) {
                                    Icon(Icons.Default.Layers, contentDescription = null, tint = InkoraBlue, modifier = Modifier.size(14.dp))
                                    Spacer(Modifier.width(3.dp))
                                    Text(
                                        "${pageIndex + 1}/$pageCount",
                                        style = MaterialTheme.typography.labelLarge,
                                        color = InkoraInk
                                    )
                                }
                                IconButton(
                                    enabled = pageIndex < pageCount - 1 && busyMessage == null,
                                    onClick = {
                                        scope.launch {
                                            val rec = withContext(Dispatchers.IO) {
                                                pageManager.syncActiveState(layers, selectedLayerId, multiQueue)
                                                pageManager.switchTo(pageIndex + 1)
                                            }
                                            bindActivePage(rec)
                                        }
                                    },
                                    modifier = Modifier.size(26.dp)
                                ) {
                                    Icon(Icons.Default.ChevronRight, contentDescription = "Halaman berikutnya", modifier = Modifier.size(18.dp))
                                }
                            }
                        }

                        Row(verticalAlignment = Alignment.CenterVertically) {
                            IconButton(
                                enabled = busyMessage == null,
                                onClick = { isFullscreenPreview = true },
                                modifier = Modifier.size(34.dp)
                            ) {
                                Icon(Icons.Default.Fullscreen, contentDescription = "Pratinjau layar penuh", modifier = Modifier.size(20.dp))
                            }
                            IconButton(
                                enabled = busyMessage == null,
                                onClick = { showExportSheet = true },
                                modifier = Modifier.size(34.dp)
                            ) {
                                Icon(Icons.Default.SaveAlt, contentDescription = "Ekspor gambar", tint = InkoraBlue, modifier = Modifier.size(20.dp))
                            }
                            IconButton(
                                enabled = canUndo && busyMessage == null,
                                onClick = {
                                    val res = activeUndoManager.undo(baseBitmap) ?: return@IconButton
                                    layers = res.layers
                                    selectedLayerId = res.selectedLayerId
                                    if (res.rasterChanged) bitmapRevision++
                                    undoVersion++
                                },
                                modifier = Modifier.size(34.dp)
                            ) {
                                Icon(Icons.AutoMirrored.Filled.Undo, contentDescription = "Urungkan", modifier = Modifier.size(20.dp))
                            }
                            IconButton(
                                enabled = canRedo && busyMessage == null,
                                onClick = {
                                    val res = activeUndoManager.redo(baseBitmap) ?: return@IconButton
                                    layers = res.layers
                                    selectedLayerId = res.selectedLayerId
                                    if (res.rasterChanged) bitmapRevision++
                                    undoVersion++
                                },
                                modifier = Modifier.size(34.dp)
                            ) {
                                Icon(Icons.AutoMirrored.Filled.Redo, contentDescription = "Ulangi", modifier = Modifier.size(20.dp))
                            }
                        }
                    }

                    // Bar kontekstual sesuai alat aktif
                    when (activeTool) {
                        EditorTool.CLEAN -> {
                            Column(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .background(InkoraShade)
                                    .padding(horizontal = 10.dp, vertical = 6.dp),
                                verticalArrangement = Arrangement.spacedBy(6.dp)
                            ) {
                                Row(
                                    modifier = Modifier
                                        .fillMaxWidth()
                                        .horizontalScroll(rememberScrollState()),
                                    verticalAlignment = Alignment.CenterVertically,
                                    horizontalArrangement = Arrangement.spacedBy(8.dp)
                                ) {
                                    InkoraSegmentedControl(
                                        options = listOf(
                                            SegmentedOption(BubbleCleanMode.STANDARD, "Standar"),
                                            SegmentedOption(BubbleCleanMode.SMART_REPAIR, "Smart Repair")
                                        ),
                                        selected = cleanMode,
                                        onSelect = { cleanMode = it }
                                    )
                                    InkoraToggleChip(
                                        label = "Hapus teks lama",
                                        checked = cleanOnInsert,
                                        onClick = { cleanOnInsert = !cleanOnInsert }
                                    )
                                }
                                Row(
                                    modifier = Modifier
                                        .fillMaxWidth()
                                        .horizontalScroll(rememberScrollState()),
                                    verticalAlignment = Alignment.CenterVertically,
                                    horizontalArrangement = Arrangement.spacedBy(8.dp)
                                ) {
                                    InkoraSegmentedControl(
                                        options = listOf(
                                            SegmentedOption(AutoCleanScope.BALLOONS_ONLY, AutoCleanScope.BALLOONS_ONLY.labelId),
                                            SegmentedOption(AutoCleanScope.ALL, AutoCleanScope.ALL.labelId)
                                        ),
                                        selected = autoCleanScope,
                                        onSelect = { autoCleanScope = it }
                                    )
                                    Button(
                                        enabled = busyMessage == null,
                                        onClick = ::runAutoCleanPage
                                    ) {
                                        Icon(Icons.Default.AutoAwesome, contentDescription = null, modifier = Modifier.size(16.dp))
                                        Spacer(Modifier.width(5.dp))
                                        Text("Auto Bersihkan")
                                    }
                                }
                            }
                        }
                        EditorTool.REPAIR -> {
                            RepairQuickBar(
                                settings = repairSettings,
                                hasPendingMask = pendingRepairBox != null,
                                hasLastRepair = lastRepairSnapshot != null,
                                autoInkPickMode = autoInkPickMode,
                                onSettingsChange = { repairSettings = it },
                                onToggleAutoInkPick = {
                                    autoInkPickMode = !autoInkPickMode
                                    if (autoInkPickMode) showToast("Ketuk balon untuk menandai tinta otomatis (Auto Ink).")
                                },
                                onOpenOptions = { showRepairOptionsSheet = true },
                                onClearMask = ::clearRepairMask,
                                onApplyRepair = { pendingRepairBox?.let(::runHarvestRepair) },
                                onPeekOriginalChanged = { isPeekingOriginal = it },
                                onDismissLastRepair = {
                                    lastRepairSnapshot?.recycle()
                                    lastRepairSnapshot = null
                                    isPeekingOriginal = false
                                }
                            )
                        }
                        EditorTool.BRUSH -> {
                            BrushQuickBar(
                                settings = brushSettings,
                                cloneSource = cloneSource,
                                pickingCloneSource = pickingCloneSource,
                                onSettingsChange = {
                                    brushSettings = it
                                    if (it.mode == BrushMode.PAINT) pickingCloneSource = false
                                },
                                onOpenColorPicker = { colorPickerTarget = ColorTarget.BRUSH },
                                onPickEyedropper = { startEyedropper(ColorTarget.BRUSH, fromProperties = false) },
                                onTogglePickCloneSource = {
                                    pickingCloneSource = !pickingCloneSource
                                    if (pickingCloneSource) showToast("Ketuk area gambar untuk memilih titik sumber kloning.")
                                },
                                onOpenOptions = { showBrushOptionsSheet = true }
                            )
                        }
                        EditorTool.MULTI -> {
                            MultiQuickBar(
                                settings = multiSettings,
                                queueCount = multiQueue.size,
                                remainingScriptCount = scriptQueue.remainingCount,
                                onSettingsChange = { multiSettings = it },
                                onOpenQueueSheet = { showMultiQueueSheet = true },
                                onRunCleanOnly = { runMultiBatch(withText = false) },
                                onRunFillScript = { runMultiBatch(withText = true) },
                                onReflowPage = ::reflowAllPageBalloons
                            )
                        }
                        EditorTool.EYEDROPPER -> {
                            Row(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .background(InkoraShade)
                                    .padding(horizontal = 12.dp, vertical = 6.dp),
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.SpaceBetween
                            ) {
                                Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                                    Icon(Icons.Default.Colorize, contentDescription = null, tint = InkoraBlue, modifier = Modifier.size(18.dp))
                                    Text(
                                        "Mode Pipet (${eyedropperTarget?.title ?: "Warna"}) — seret di kanvas",
                                        style = MaterialTheme.typography.bodySmall
                                    )
                                }
                                TextButton(onClick = {
                                    activeTool = toolBeforeEyedropper
                                    eyedropperTarget = null
                                }) {
                                    Text("Batal")
                                }
                            }
                        }
                        EditorTool.SELECT, EditorTool.TEXT -> Unit
                    }
                }
            }
            }
        },
        bottomBar = {
            if (!isFullscreenPreview) {
            // Bottom bar scrollable horizontal dengan gradien tepi halus agar tidak terasa terpotong di layar HP sempit
            val bottomScrollState = rememberScrollState()
            Surface(tonalElevation = 3.dp, shadowElevation = 6.dp, color = Color.White) {
                Box(
                    modifier = Modifier
                        .fillMaxWidth()
                        .navigationBarsPadding()
                ) {
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .horizontalScroll(bottomScrollState)
                            .padding(horizontal = 10.dp, vertical = 6.dp),
                        horizontalArrangement = Arrangement.spacedBy(6.dp),
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        BottomToolTab(
                            label = "Bersih",
                            icon = Icons.Default.AutoFixHigh,
                            selected = activeTool == EditorTool.CLEAN,
                            onClick = { activeTool = EditorTool.CLEAN }
                        )
                        BottomToolTab(
                            label = "Pulihkan",
                            icon = Icons.Default.Healing,
                            selected = activeTool == EditorTool.REPAIR,
                            onClick = { activeTool = EditorTool.REPAIR }
                        )
                        BottomToolTab(
                            label = "Kuas",
                            icon = Icons.Default.Brush,
                            selected = activeTool == EditorTool.BRUSH,
                            onClick = { activeTool = EditorTool.BRUSH }
                        )
                        BottomToolTab(
                            label = if (multiQueue.isNotEmpty()) "Multi (${multiQueue.size})" else "Multi",
                            icon = Icons.Default.GridView,
                            selected = activeTool == EditorTool.MULTI,
                            onClick = { activeTool = EditorTool.MULTI }
                        )
                        BottomToolTab(
                            label = "Teks",
                            icon = Icons.Default.TextFields,
                            selected = activeTool == EditorTool.TEXT,
                            onClick = { activeTool = EditorTool.TEXT }
                        )
                        BottomToolTab(
                            label = "Properti",
                            icon = Icons.Default.Tune,
                            selected = showPropertiesSheet,
                            onClick = {
                                if (selectedLayer != null) showPropertiesSheet = true
                                else showToast("Pilih atau tambah layer teks terlebih dahulu.")
                            }
                        )
                        BottomToolTab(
                            label = if (scriptQueue.remainingCount > 0) "Naskah (${scriptQueue.remainingCount})" else "Naskah",
                            icon = Icons.Default.Description,
                            selected = showScriptSheet,
                            onClick = { showScriptSheet = true }
                        )
                        BottomToolTab(
                            label = "Gaya",
                            icon = Icons.Default.Style,
                            selected = showStylesSheet,
                            onClick = { showStylesSheet = true }
                        )
                    }
                    if (bottomScrollState.canScrollBackward) {
                        Box(
                            modifier = Modifier
                                .align(Alignment.CenterStart)
                                .width(20.dp)
                                .height(54.dp)
                                .background(Brush.horizontalGradient(listOf(Color.White, Color.Transparent)))
                        )
                    }
                    if (bottomScrollState.canScrollForward) {
                        Box(
                            modifier = Modifier
                                .align(Alignment.CenterEnd)
                                .width(20.dp)
                                .height(54.dp)
                                .background(Brush.horizontalGradient(listOf(Color.Transparent, Color.White)))
                        )
                    }
                }
            }
            }
        }
    ) { innerPadding ->
        Box(
            modifier = Modifier
                .fillMaxSize()
                .padding(innerPadding)
        ) {
            EditorCanvas(
                pageId = currentPageRec.id,
                baseBitmap = baseBitmap,
                bitmapRevision = bitmapRevision,
                maskOverlay = maskBitmap,
                maskRevision = maskRevision,
                peekSnapshot = lastRepairSnapshot,
                isPeekingOriginal = isPeekingOriginal,
                layers = layers,
                renderedLayers = renderedLayers,
                selectedLayerId = selectedLayerId,
                activeTool = activeTool,
                repairSettings = repairSettings,
                autoInkPickMode = autoInkPickMode,
                brushSettings = brushSettings,
                cloneSource = cloneSource,
                pickingCloneSource = pickingCloneSource,
                multiRegions = multiQueue,
                multiSettings = multiSettings,
                previewMode = isFullscreenPreview,
                textRenderer = textRenderer,
                onSelectLayer = { id ->
                    selectedLayerId = id
                    if (id != null) activeTool = EditorTool.SELECT
                },
                onOpenLayerProperties = { id ->
                    selectedLayerId = id
                    activeTool = EditorTool.SELECT
                    showPropertiesSheet = true
                },
                onCleanTap = ::handleCleanTap,
                onAddTextTap = { ix, iy ->
                    val before = layers
                    val beforeSel = selectedLayerId
                    val newLayer = TextLayer(text = "Teks baru", x = ix, y = iy)
                    val next = before + newLayer
                    activeUndoManager.recordLayerChange(before, beforeSel, next, newLayer.id)
                    layers = next
                    selectedLayerId = newLayer.id
                    activeTool = EditorTool.SELECT
                    showPropertiesSheet = true
                    undoVersion++
                },
                onRepairStrokeFinished = { pts ->
                    CanvasPaintOps.drawMaskStroke(maskBitmap, pts, repairSettings.brushSize.toFloat())
                    maskRevision++
                    val strokeBox = RepairMaskHelper.strokeBoundingBox(
                        pts,
                        repairSettings.brushSize / 2f,
                        baseBitmap.width,
                        baseBitmap.height
                    )
                    if (strokeBox != null) {
                        val merged = pendingRepairBox?.merge(strokeBox) ?: strokeBox
                        pendingRepairBox = merged
                        if (!repairSettings.combineStrokes) runHarvestRepair(merged)
                    }
                },
                onRepairRectFinished = { x0, y0, x1, y1 ->
                    CanvasPaintOps.drawMaskRect(maskBitmap, x0, y0, x1, y1)
                    maskRevision++
                    val rectBox = HarvestBox(
                        min(x0, x1).toDouble().coerceIn(0.0, baseBitmap.width.toDouble()),
                        min(y0, y1).toDouble().coerceIn(0.0, baseBitmap.height.toDouble()),
                        max(x0, x1).toDouble().coerceIn(0.0, baseBitmap.width.toDouble()),
                        max(y0, y1).toDouble().coerceIn(0.0, baseBitmap.height.toDouble())
                    )
                    val merged = pendingRepairBox?.merge(rectBox) ?: rectBox
                    pendingRepairBox = merged
                    if (!repairSettings.combineStrokes) runHarvestRepair(merged)
                },
                onAutoInkTap = ::handleAutoInkTap,
                onPickCloneSource = { sx, sy ->
                    cloneSource = sx to sy
                    pickingCloneSource = false
                    showToast("Titik sumber kloning diatur (${sx.roundToInt()}, ${sy.roundToInt()}).")
                },
                onBrushStrokeFinished = ::handleBrushStrokeFinished,
                onMultiTap = ::handleMultiTap,
                onMultiBoxFinished = ::handleMultiBoxFinished,
                onEyedropperCommit = { argb, hex ->
                    val target = eyedropperTarget ?: ColorTarget.BRUSH
                    applyColorToTarget(target, argb)
                    activeTool = toolBeforeEyedropper
                    eyedropperTarget = null
                    if (reopenPropertiesAfterEyedropper && selectedLayerId != null) {
                        showPropertiesSheet = true
                    }
                    reopenPropertiesAfterEyedropper = false
                    showToast("Warna $hex dipakai.")
                },
                onUpdateLayerLive = { updated, coalesceKey -> applyLayerEdit(updated, coalesceKey) },
                onRequestReflow = { id ->
                    val target = layers.firstOrNull { it.id == id } ?: return@EditorCanvas
                    applyLayerEdit(TypesetEngine.reflow(target, measurer), "resize_$id")
                }
            )

            // Tombol keluar Pratinjau Layar Penuh
            if (isFullscreenPreview) {
                Surface(
                    shape = RoundedCornerShape(24.dp),
                    shadowElevation = 6.dp,
                    color = InkoraInk.copy(alpha = 0.88f),
                    modifier = Modifier
                        .align(Alignment.TopEnd)
                        .statusBarsPadding()
                        .padding(12.dp)
                        .clickable { isFullscreenPreview = false }
                ) {
                    Row(
                        modifier = Modifier.padding(horizontal = 14.dp, vertical = 8.dp),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(6.dp)
                    ) {
                        Icon(Icons.Default.FullscreenExit, contentDescription = "Keluar pratinjau", tint = Color.White, modifier = Modifier.size(18.dp))
                        Text("Keluar Pratinjau", color = Color.White, style = MaterialTheme.typography.bodySmall)
                    }
                }
            }

            // Bar cepat melayang di kanvas untuk teks `<` / `**` yang perlu dipasang manual
            if (!isFullscreenPreview && busyMessage == null && manualScriptPending.isNotEmpty()) {
                val firstPending = manualScriptPending.first()
                Surface(
                    shape = RoundedCornerShape(14.dp),
                    shadowElevation = 6.dp,
                    color = Color.White,
                    border = BorderStroke(1.dp, Color(0xFFFED7AA)),
                    modifier = Modifier
                        .align(Alignment.BottomCenter)
                        .padding(horizontal = 12.dp, vertical = 10.dp)
                ) {
                    Row(
                        modifier = Modifier.padding(horizontal = 10.dp, vertical = 6.dp),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(8.dp)
                    ) {
                        Surface(
                            color = if (firstPending.entry.kind == ScriptEntryKind.SMALL) Color(0xFFFCE7F3) else Color(0xFFFEF3C7),
                            shape = RoundedCornerShape(6.dp)
                        ) {
                            Text(
                                text = "${firstPending.entry.displayBadge} (${manualScriptPending.size})",
                                style = MaterialTheme.typography.labelSmall,
                                fontWeight = FontWeight.Bold,
                                color = if (firstPending.entry.kind == ScriptEntryKind.SMALL) Color(0xFFBE185D) else Color(0xFFB45309),
                                modifier = Modifier.padding(horizontal = 6.dp, vertical = 2.dp)
                            )
                        }
                        Text(
                            text = firstPending.entry.text,
                            style = MaterialTheme.typography.bodySmall,
                            color = InkoraInk,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                            modifier = Modifier.weight(1f)
                        )
                        TextButton(onClick = { placeManualScriptEntry(firstPending) }) {
                            Text("Pasang", fontWeight = FontWeight.Bold)
                        }
                        IconButton(
                            onClick = { manualScriptPending = manualScriptPending.filterNot { it.id == firstPending.id } },
                            modifier = Modifier.size(24.dp)
                        ) {
                            Icon(Icons.Default.Close, contentDescription = "Abaikan", tint = InkoraMuted, modifier = Modifier.size(16.dp))
                        }
                    }
                }
            }

            // Indikator loading + tombol Batal coroutine (CancelToken)
            if (busyMessage != null) {
                Surface(
                    shape = RoundedCornerShape(24.dp),
                    shadowElevation = 6.dp,
                    color = InkoraInk,
                    modifier = Modifier
                        .align(Alignment.TopCenter)
                        .padding(top = 12.dp)
                ) {
                    Row(
                        modifier = Modifier.padding(horizontal = 16.dp, vertical = 10.dp),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(10.dp)
                    ) {
                        CircularProgressIndicator(
                            modifier = Modifier.size(18.dp),
                            color = Color.White,
                            strokeWidth = 2.dp
                        )
                        Text(busyMessage ?: "", color = Color.White, style = MaterialTheme.typography.bodySmall)
                        IconButton(
                            onClick = { activeJob?.cancel() },
                            modifier = Modifier.size(24.dp)
                        ) {
                            Icon(Icons.Default.Close, contentDescription = "Batalkan", tint = Color.White)
                        }
                    }
                }
            }
        }
    }

    // --- Sheets Fase 4: Ekspor 5 Mode, Proyek .inkora, Konfirmasi Belum Disimpan ---

    if (showExportSheet) {
        ExportSheet(
            pageCount = pageCount,
            activePageWidth = baseBitmap.width,
            activePageHeight = baseBitmap.height,
            onExportToGallery = ::runExportToGallery,
            onShareCurrentPage = ::runShareCurrentPage,
            onDismiss = { showExportSheet = false }
        )
    }

    if (showProjectSheet) {
        ProjectSheet(
            projectTitle = projectTitle,
            pageCount = pageCount,
            hasUnsavedChanges = hasUnsavedChanges,
            rustEngineVersion = rustEngineVersion,
            isCheckingUpdate = isCheckingUpdate,
            onTitleChange = { projectTitle = it },
            onSaveProject = {
                val safeName = ExportAndDecodeSafety.sanitizeFileBase(projectTitle) + ".inkora"
                projectSaveLauncher.launch(safeName)
            },
            onOpenProject = {
                confirmIfUnsaved("Proyek saat ini memiliki perubahan yang belum disimpan. Tetap buka proyek lain?") {
                    projectOpenLauncher.launch(arrayOf("application/octet-stream", "application/json", "*/*"))
                }
            },
            onImportMultipleImages = {
                multiImagePicker.launch(
                    PickVisualMediaRequest(ActivityResultContracts.PickVisualMedia.ImageOnly)
                )
            },
            onNewPracticeProject = {
                confirmIfUnsaved("Muat ulang Halaman Latihan Multi V5? Perubahan proyek saat ini akan diganti.") {
                    scope.launch {
                        val rec = withContext(Dispatchers.IO) {
                            pageManager.initWithFirstPage("Latihan Multi V5", DemoPages.createPracticePage(fontManager))
                        }
                        projectTitle = "Latihan Multi V5"
                        scriptQueue = ScriptQueueState()
                        bindActivePage(rec)
                        hasUnsavedChanges = false
                        showToast("Halaman Latihan Multi V5 dimuat ulang.")
                    }
                }
            },
            onCheckUpdate = {
                if (!isCheckingUpdate) {
                    isCheckingUpdate = true
                    scope.launch {
                        try {
                            when (val result = AppUpdater.checkForUpdate(context, manual = true)) {
                                is UpdateCheckResult.Available -> {
                                    showProjectSheet = false
                                    updateError = null
                                    downloadedApkFile = null
                                    needsInstallPermission = false
                                    updateDownloadProgress = 0
                                    availableUpdate = result.info
                                }
                                is UpdateCheckResult.UpToDate, is UpdateCheckResult.Skipped -> {
                                    showToast("Sudah versi terbaru (v${BuildConfig.VERSION_NAME}).")
                                }
                                is UpdateCheckResult.Error -> {
                                    showToast(result.message)
                                }
                            }
                        } finally {
                            isCheckingUpdate = false
                        }
                    }
                }
            },
            onDismiss = { showProjectSheet = false }
        )
    }

    availableUpdate?.let { updateInfo ->
        fun launchInstaller(apkFile: File) {
            if (!AppUpdater.canInstallPackages(context)) {
                needsInstallPermission = true
                return
            }
            needsInstallPermission = false
            runCatching {
                context.startActivity(AppUpdater.createInstallApkIntent(context, apkFile))
            }.onFailure { err ->
                updateError = "Gagal membuka installer: ${err.message ?: "kesalahan sistem"}"
            }
        }

        UpdateDialog(
            info = updateInfo,
            isDownloading = isDownloadingUpdate,
            downloadProgress = updateDownloadProgress,
            errorMessage = updateError,
            needsInstallPermission = needsInstallPermission,
            downloadedReady = downloadedApkFile?.isFile == true,
            onStartUpdate = {
                if (!isDownloadingUpdate) {
                    updateError = null
                    needsInstallPermission = false
                    updateDownloadProgress = 0
                    isDownloadingUpdate = true
                    updateDownloadJob = scope.launch {
                        try {
                            val result = AppUpdater.downloadAndVerifyApk(
                                context = context,
                                info = updateInfo,
                                onProgress = { pct -> updateDownloadProgress = pct }
                            )
                            result.onSuccess { apkFile ->
                                downloadedApkFile = apkFile
                                launchInstaller(apkFile)
                            }.onFailure { err ->
                                if (err !is kotlinx.coroutines.CancellationException) {
                                    updateError = err.message ?: "Gagal mengunduh pembaruan."
                                }
                            }
                        } finally {
                            isDownloadingUpdate = false
                            updateDownloadJob = null
                        }
                    }
                }
            },
            onCancelDownload = {
                updateDownloadJob?.cancel()
                updateDownloadJob = null
                isDownloadingUpdate = false
                updateDownloadProgress = 0
                updateError = "Unduhan dibatalkan."
            },
            onOpenInstallPermission = {
                runCatching {
                    context.startActivity(AppUpdater.createUnknownSourcesSettingsIntent(context))
                }.onFailure {
                    updateError = "Tidak dapat membuka pengaturan izin instalasi."
                }
            },
            onInstallDownloaded = {
                val apkFile = downloadedApkFile
                if (apkFile != null && apkFile.isFile) {
                    launchInstaller(apkFile)
                } else {
                    updateError = "Berkas APK tidak ditemukan. Silakan unduh ulang."
                }
            },
            onSkipVersion = {
                AppUpdater.skipVersion(context, updateInfo.versionCode)
                availableUpdate = null
                showToast("Versi v${updateInfo.versionName} dilewati.")
            },
            onDismiss = {
                if (!isDownloadingUpdate) {
                    availableUpdate = null
                }
            }
        )
    }

    val confirmAct = pendingConfirmAction
    val confirmMsg = pendingConfirmMessage
    if (confirmAct != null && confirmMsg != null) {
        UnsavedChangesDialog(
            title = "Perubahan Belum Disimpan",
            message = confirmMsg,
            confirmLabel = "Lanjutkan",
            onConfirm = {
                pendingConfirmAction = null
                pendingConfirmMessage = null
                confirmAct()
            },
            onDismiss = {
                pendingConfirmAction = null
                pendingConfirmMessage = null
            }
        )
    }

    // --- Sheets Fase 3B ---

    if (showRepairOptionsSheet) {
        RepairOptionsSheet(
            settings = repairSettings,
            hasPendingMask = pendingRepairBox != null,
            onSettingsChange = { repairSettings = it },
            onApplyRepair = { pendingRepairBox?.let(::runHarvestRepair) },
            onDismiss = { showRepairOptionsSheet = false }
        )
    }

    if (showBrushOptionsSheet) {
        BrushOptionsSheet(
            settings = brushSettings,
            onSettingsChange = { brushSettings = it },
            onOpenColorPicker = { colorPickerTarget = ColorTarget.BRUSH },
            onPickEyedropper = { startEyedropper(ColorTarget.BRUSH, fromProperties = false) },
            onDismiss = { showBrushOptionsSheet = false }
        )
    }

    // --- Sheets Fase 3C: Multi, Naskah, Gaya Balon, Multi-Halaman ---

    if (showMultiQueueSheet) {
        MultiQueueSheet(
            queue = multiQueue,
            scriptRemaining = scriptQueue.remainingLines,
            settings = multiSettings,
            onSettingsChange = { multiSettings = it },
            onResortReadingOrder = { rtl ->
                multiSettings = multiSettings.copy(rtl = rtl)
                multiQueue = MultiRegionManager.sortReadingOrder(multiQueue, rtl)
            },
            onMoveUp = { idx ->
                if (idx > 0 && idx < multiQueue.size) {
                    val next = multiQueue.toMutableList()
                    val item = next.removeAt(idx)
                    next.add(idx - 1, item)
                    multiQueue = next
                }
            },
            onRemove = { idx ->
                if (idx in multiQueue.indices) {
                    multiQueue = multiQueue.toMutableList().apply { removeAt(idx) }
                }
            },
            onChangeKind = { idx, kind ->
                if (idx in multiQueue.indices) {
                    multiQueue = multiQueue.toMutableList().apply { this[idx] = this[idx].copy(kind = kind) }
                }
            },
            onClearQueue = { multiQueue = emptyList() },
            onReflowPage = ::reflowAllPageBalloons,
            onRunCleanOnly = { runMultiBatch(withText = false) },
            onRunFillScript = { runMultiBatch(withText = true) },
            onDismiss = { showMultiQueueSheet = false }
        )
    }

    if (showScriptSheet) {
        ScriptSheet(
            queueState = scriptQueue,
            manualPending = manualScriptPending,
            autoFillCleanToo = autoFillCleanToo,
            matchSmallToRemaining = matchSmallToRemaining,
            onToggleAutoFillCleanToo = { autoFillCleanToo = !autoFillCleanToo },
            onToggleMatchSmallToRemaining = { matchSmallToRemaining = !matchSmallToRemaining },
            onAutoFill = ::runAutoFillFromScript,
            onPlaceManualPending = ::placeManualScriptEntry,
            onDismissManualPending = { id ->
                manualScriptPending = manualScriptPending.filterNot { it.id == id }
            },
            onUpdateQueue = { scriptQueue = it },
            onImportScriptFile = {
                scriptPicker.launch(arrayOf("text/plain", "text/tab-separated-values", "application/x-subrip", "*/*"))
            },
            onDismiss = { showScriptSheet = false }
        )
    }

    if (showStylesSheet) {
        BubbleStylesSheet(
            styleStore = styleStore,
            storeRevision = styleStoreRevision,
            selectedLayer = selectedLayer,
            autoStyles = multiSettings.autoStyles,
            onToggleAutoStyles = { multiSettings = multiSettings.copy(autoStyles = it) },
            onSaveStyleFromLayer = { kind, name, data ->
                if (styleStore.saveStyle(kind, name, data)) {
                    styleStoreRevision++
                    showToast("Gaya \"$name\" disimpan sebagai Gaya Utama.")
                } else {
                    showToast("Batas 60 gaya per jenis tercapai atau nama kosong.")
                }
            },
            onApplyStyleToLayer = { kind, entry ->
                val target = selectedLayer ?: return@BubbleStylesSheet
                val styled = entry.style.applyToLayer(target, kind)
                val finalLayer = if (styled.flow != TextFlow.AUTO || styled.rowCount > 0) {
                    TypesetEngine.reflow(styled, measurer)
                } else {
                    styled
                }
                applyLayerEdit(finalLayer)
                showToast("Gaya \"${entry.name}\" diterapkan.")
            },
            onSetPrimary = { kind, idx ->
                if (styleStore.setAsPrimary(kind, idx)) {
                    styleStoreRevision++
                    showToast("Gaya utama diperbarui.")
                }
            },
            onDeleteStyle = { kind, idx ->
                if (styleStore.deleteStyle(kind, idx)) {
                    styleStoreRevision++
                    showToast("Gaya dihapus.")
                }
            },
            onImportStylesJson = { stylesImportPicker.launch(arrayOf("application/json", "text/plain", "*/*")) },
            onExportStylesJson = { stylesExportLauncher.launch("Inkora-Gaya.json") },
            onDismiss = { showStylesSheet = false }
        )
    }

    if (showPagesSheet) {
        val summaries = remember(pagesVersion, layers.size, multiQueue.size) {
            pageManager.syncActiveState(layers, selectedLayerId, multiQueue)
            pageManager.summaries()
        }
        PagesSheet(
            pages = summaries,
            onSelectPage = { targetIdx ->
                scope.launch {
                    val rec = withContext(Dispatchers.IO) {
                        pageManager.syncActiveState(layers, selectedLayerId, multiQueue)
                        pageManager.switchTo(targetIdx)
                    }
                    bindActivePage(rec)
                }
            },
            onAddFromGallery = {
                pendingAddPageFromGallery = true
                imagePicker.launch(PickVisualMediaRequest(ActivityResultContracts.PickVisualMedia.ImageOnly))
            },
            onAddPracticePage = {
                scope.launch {
                    val rec = withContext(Dispatchers.IO) {
                        pageManager.syncActiveState(layers, selectedLayerId, multiQueue)
                        val demo = DemoPages.createPracticePage(fontManager)
                        pageManager.addPage("Latihan Multi V5", demo)
                    }
                    bindActivePage(rec)
                    showToast("Halaman Latihan Multi V5 ditambahkan.")
                }
            },
            onDuplicateCurrent = {
                scope.launch {
                    val rec = withContext(Dispatchers.IO) {
                        pageManager.syncActiveState(layers, selectedLayerId, multiQueue)
                        pageManager.duplicateCurrentPage()
                    }
                    bindActivePage(rec)
                    showToast("Halaman diduplikasi.")
                }
            },
            onDeletePage = { delIdx ->
                scope.launch {
                    val rec = withContext(Dispatchers.IO) {
                        pageManager.syncActiveState(layers, selectedLayerId, multiQueue)
                        pageManager.deletePage(delIdx)
                    }
                    if (rec != null) {
                        bindActivePage(rec)
                        showToast("Halaman dihapus.")
                    }
                }
            },
            onDismiss = { showPagesSheet = false }
        )
    }

    // --- Sheet Properti Tipografi & Pemilih Warna ---

    if (showPropertiesSheet && selectedLayer != null) {
        ModalBottomSheet(onDismissRequest = { showPropertiesSheet = false }) {
            TextPropertiesSheetContent(
                layer = selectedLayer,
                fonts = availableFonts,
                onUpdate = { next, key, autoRefit -> applyLayerEdit(next, key, autoRefitIfBound = autoRefit) },
                onReflow = { target ->
                    applyLayerEdit(TypesetEngine.reflow(target.copy(rows = null), measurer))
                },
                onOpenColorPicker = { target -> colorPickerTarget = target },
                onImportFont = {
                    fontPicker.launch(arrayOf("font/ttf", "font/otf", "application/x-font-ttf", "application/octet-stream"))
                },
                onDelete = {
                    val before = layers
                    val next = before.filterNot { it.id == selectedLayer.id }
                    activeUndoManager.recordLayerChange(before, selectedLayer.id, next, null)
                    layers = next
                    selectedLayerId = null
                    showPropertiesSheet = false
                    undoVersion++
                }
            )
        }
    }

    val activeColorTarget = colorPickerTarget
    if (activeColorTarget != null && (activeColorTarget == ColorTarget.BRUSH || selectedLayer != null)) {
        val currentArgb = when (activeColorTarget) {
            ColorTarget.FILL -> selectedLayer!!.colorArgb
            ColorTarget.FILL_GRADIENT -> selectedLayer!!.gradientToArgb
            ColorTarget.STROKE -> selectedLayer!!.strokeColorArgb
            ColorTarget.STROKE_GRADIENT -> selectedLayer!!.strokeGradientToArgb
            ColorTarget.SHADOW -> selectedLayer!!.shadowColorArgb
            ColorTarget.BRUSH -> brushSettings.colorArgb
        }
        ColorPickerSheet(
            title = activeColorTarget.title,
            initialArgb = currentArgb,
            onDismiss = { colorPickerTarget = null },
            onColorSelected = { argb -> applyColorToTarget(activeColorTarget, argb) },
            onPickEyedropper = {
                startEyedropper(
                    target = activeColorTarget,
                    fromProperties = activeColorTarget != ColorTarget.BRUSH
                )
            }
        )
    }
}

@Composable
private fun BottomToolTab(
    label: String,
    icon: ImageVector,
    selected: Boolean,
    onClick: () -> Unit
) {
    Column(
        horizontalAlignment = Alignment.CenterHorizontally,
        modifier = Modifier
            .clip(RoundedCornerShape(14.dp))
            .clickable(onClick = onClick)
            .padding(horizontal = 6.dp, vertical = 4.dp)
    ) {
        Box(
            contentAlignment = Alignment.Center,
            modifier = Modifier
                .clip(RoundedCornerShape(14.dp))
                .background(if (selected) Color(0xFFE0E8FF) else Color.Transparent)
                .padding(horizontal = 12.dp, vertical = 4.dp)
        ) {
            Icon(
                imageVector = icon,
                contentDescription = label,
                tint = if (selected) InkoraBlue else Color(0xFF475569),
                modifier = Modifier.size(20.dp)
            )
        }
        Spacer(Modifier.height(2.dp))
        Text(
            text = label,
            style = MaterialTheme.typography.bodySmall,
            fontWeight = if (selected) FontWeight.Bold else FontWeight.Medium,
            color = if (selected) InkoraBlue else Color(0xFF475569),
            maxLines = 1
        )
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun TextPropertiesSheetContent(
    layer: TextLayer,
    fonts: List<String>,
    onUpdate: (TextLayer, coalesceKey: String?, autoRefit: Boolean) -> Unit,
    onReflow: (TextLayer) -> Unit,
    onOpenColorPicker: (ColorTarget) -> Unit,
    onImportFont: () -> Unit,
    onDelete: () -> Unit
) {
    Column(
        modifier = Modifier
            .fillMaxWidth()
            .navigationBarsPadding()
            .verticalScroll(rememberScrollState())
            .padding(horizontal = 20.dp, vertical = 6.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp)
    ) {
        Row(
            modifier = Modifier.fillMaxWidth(),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.SpaceBetween
        ) {
            Text("Properti Teks", style = MaterialTheme.typography.titleMedium)
            IconButton(onClick = onDelete) {
                Icon(Icons.Default.Delete, contentDescription = "Hapus layer", tint = InkoraDanger)
            }
        }

        OutlinedTextField(
            value = layer.text,
            onValueChange = { txt -> onUpdate(layer.copy(text = txt, rows = null), "text_${layer.id}", true) },
            label = { Text("Isi dialog") },
            minLines = 2,
            maxLines = 4,
            modifier = Modifier.fillMaxWidth()
        )

        Row(
            modifier = Modifier.fillMaxWidth(),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.SpaceBetween
        ) {
            Text("Font", style = MaterialTheme.typography.labelLarge)
            TextButton(onClick = onImportFont) { Text("+ Impor TTF/OTF") }
        }
        Row(
            modifier = Modifier.horizontalScroll(rememberScrollState()),
            horizontalArrangement = Arrangement.spacedBy(8.dp)
        ) {
            fonts.forEach { family ->
                FilterChip(
                    selected = layer.fontFamily.equals(family, ignoreCase = true),
                    onClick = { onReflow(layer.copy(fontFamily = family)) },
                    label = { Text(family) }
                )
            }
        }

        Text("Ukuran: ${layer.size} px", style = MaterialTheme.typography.bodySmall)
        Slider(
            value = layer.size.toFloat(),
            onValueChange = { onUpdate(layer.copy(size = it.roundToInt(), rows = null), "size_${layer.id}", false) },
            valueRange = 8f..120f
        )

        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.spacedBy(6.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            FilterChip(
                selected = layer.bold,
                onClick = { onUpdate(layer.copy(bold = !layer.bold, rows = null), null, true) },
                label = { Icon(Icons.Default.FormatBold, contentDescription = "Tebal", modifier = Modifier.size(18.dp)) }
            )
            FilterChip(
                selected = layer.italic,
                onClick = { onUpdate(layer.copy(italic = !layer.italic, rows = null), null, true) },
                label = { Icon(Icons.Default.FormatItalic, contentDescription = "Miring", modifier = Modifier.size(18.dp)) }
            )
            FilterChip(
                selected = layer.underline,
                onClick = { onUpdate(layer.copy(underline = !layer.underline), null, false) },
                label = { Icon(Icons.Default.FormatUnderlined, contentDescription = "Garis bawah", modifier = Modifier.size(18.dp)) }
            )
            Spacer(Modifier.weight(1f))
            listOf(
                TextAlignMode.LEFT to Icons.AutoMirrored.Filled.FormatAlignLeft,
                TextAlignMode.CENTER to Icons.Default.FormatAlignCenter,
                TextAlignMode.RIGHT to Icons.AutoMirrored.Filled.FormatAlignRight
            ).forEach { (mode, icon) ->
                FilterChip(
                    selected = layer.align == mode,
                    onClick = { onUpdate(layer.copy(align = mode), null, false) },
                    label = { Icon(icon, contentDescription = mode.labelId, modifier = Modifier.size(18.dp)) }
                )
            }
        }

        Text(
            "Jarak baris: ${layer.leading}%  •  Spasi huruf: ${layer.tracking}  •  Opasitas: ${layer.opacity}%",
            style = MaterialTheme.typography.bodySmall
        )
        Slider(
            value = layer.leading.toFloat(),
            onValueChange = { onUpdate(layer.copy(leading = it.roundToInt(), rows = null), "lead_${layer.id}", true) },
            valueRange = 80f..180f
        )
        Slider(
            value = layer.tracking.toFloat(),
            onValueChange = { onUpdate(layer.copy(tracking = it.roundToInt(), rows = null), "track_${layer.id}", true) },
            valueRange = -10f..40f
        )
        Slider(
            value = layer.opacity.toFloat(),
            onValueChange = { onUpdate(layer.copy(opacity = it.roundToInt()), "opac_${layer.id}", false) },
            valueRange = 10f..100f
        )

        HorizontalDivider(color = InkoraBorder)

        Text("Pola Baris (Typeset)", style = MaterialTheme.typography.labelLarge)
        FlowRow(horizontalArrangement = Arrangement.spacedBy(6.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
            TextFlow.entries.forEach { flow ->
                FilterChip(
                    selected = layer.flow == flow,
                    onClick = { onReflow(layer.copy(flow = flow)) },
                    label = { Text(flow.labelId) }
                )
            }
        }
        if (layer.flow != TextFlow.MANUAL) {
            Text(
                if (layer.rowCount == 0) "Target baris: Otomatis" else "Target baris: ${layer.rowCount} baris",
                style = MaterialTheme.typography.bodySmall
            )
            Slider(
                value = layer.rowCount.toFloat(),
                onValueChange = { onReflow(layer.copy(rowCount = it.roundToInt())) },
                valueRange = 0f..16f,
                steps = 15
            )
        }
        OutlinedButton(onClick = { onReflow(layer) }, modifier = Modifier.fillMaxWidth()) {
            Text("Susun ulang teks otomatis")
        }

        HorizontalDivider(color = InkoraBorder)

        Text("Warna, Stroke & Bayangan", style = MaterialTheme.typography.labelLarge)
        Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(12.dp)) {
            ColorChipButton("Teks", layer.colorArgb) { onOpenColorPicker(ColorTarget.FILL) }
            Row(verticalAlignment = Alignment.CenterVertically) {
                Text("Gradasi", style = MaterialTheme.typography.bodySmall)
                Spacer(Modifier.width(6.dp))
                Switch(checked = layer.gradient, onCheckedChange = { onUpdate(layer.copy(gradient = it), null, false) })
            }
            if (layer.gradient) {
                ColorChipButton("Akhir", layer.gradientToArgb) { onOpenColorPicker(ColorTarget.FILL_GRADIENT) }
            }
        }

        Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(12.dp)) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Text("Stroke", style = MaterialTheme.typography.bodySmall)
                Spacer(Modifier.width(6.dp))
                Switch(checked = layer.stroke, onCheckedChange = { onUpdate(layer.copy(stroke = it), null, false) })
            }
            if (layer.stroke) {
                ColorChipButton("Tepi", layer.strokeColorArgb) { onOpenColorPicker(ColorTarget.STROKE) }
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Text("Gradasi", style = MaterialTheme.typography.bodySmall)
                    Spacer(Modifier.width(4.dp))
                    Switch(checked = layer.strokeGradient, onCheckedChange = { onUpdate(layer.copy(strokeGradient = it), null, false) })
                }
                if (layer.strokeGradient) {
                    ColorChipButton("Akhir", layer.strokeGradientToArgb) { onOpenColorPicker(ColorTarget.STROKE_GRADIENT) }
                }
            }
        }
        if (layer.stroke) {
            Text("Tebal stroke: ${layer.strokeSize} px", style = MaterialTheme.typography.bodySmall)
            Slider(
                value = layer.strokeSize.toFloat(),
                onValueChange = { onUpdate(layer.copy(strokeSize = it.roundToInt()), "stroke_${layer.id}", false) },
                valueRange = 1f..20f
            )
        }

        Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(12.dp)) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Text("Bayangan", style = MaterialTheme.typography.bodySmall)
                Spacer(Modifier.width(6.dp))
                Switch(checked = layer.shadow, onCheckedChange = { onUpdate(layer.copy(shadow = it), null, false) })
            }
            if (layer.shadow) {
                ColorChipButton("Warna", layer.shadowColorArgb) { onOpenColorPicker(ColorTarget.SHADOW) }
            }
        }

        HorizontalDivider(color = InkoraBorder)

        Text("Efek Lengkung (Warp Rust)", style = MaterialTheme.typography.labelLarge)
        FlowRow(horizontalArrangement = Arrangement.spacedBy(6.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
            WarpKind.entries.forEach { kind ->
                FilterChip(
                    selected = layer.warp == kind,
                    onClick = { onUpdate(layer.copy(warp = kind), null, true) },
                    label = { Text(warpLabelIndonesian(kind)) }
                )
            }
        }
        if (layer.warp != WarpKind.NONE) {
            Text("Lengkungan: ${layer.bend}%", style = MaterialTheme.typography.bodySmall)
            Slider(
                value = layer.bend.toFloat(),
                onValueChange = { onUpdate(layer.copy(bend = it.roundToInt()), "bend_${layer.id}", true) },
                valueRange = -100f..100f
            )
        }

        HorizontalDivider(color = InkoraBorder)

        Row(
            modifier = Modifier.fillMaxWidth(),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.SpaceBetween
        ) {
            Column {
                Text("Perspektif 4 Sudut", style = MaterialTheme.typography.labelLarge)
                Text("Tarik 4 titik sudut langsung di kanvas", style = MaterialTheme.typography.bodySmall, color = InkoraMuted)
            }
            Switch(
                checked = layer.quad != null,
                onCheckedChange = { on ->
                    onUpdate(layer.copy(quad = if (on) TextLayer.defaultQuad() else null), null, false)
                }
            )
        }
        if (layer.quad != null) {
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                AssistChip(
                    onClick = {
                        onUpdate(layer.copy(quad = doubleArrayOf(-0.5, -0.27, 0.5, -0.65, 0.5, 0.65, -0.5, 0.27)), null, false)
                    },
                    label = { Text("Kiri") }
                )
                AssistChip(
                    onClick = {
                        onUpdate(layer.copy(quad = doubleArrayOf(-0.32, -0.58, 0.32, -0.58, 0.6, 0.58, -0.6, 0.58)), null, false)
                    },
                    label = { Text("Atas") }
                )
                AssistChip(
                    onClick = {
                        onUpdate(layer.copy(quad = doubleArrayOf(-0.5, -0.65, 0.5, -0.27, 0.5, 0.27, -0.5, 0.65)), null, false)
                    },
                    label = { Text("Kanan") }
                )
                AssistChip(
                    onClick = { onUpdate(layer.copy(quad = TextLayer.defaultQuad()), null, false) },
                    label = { Text("Reset") }
                )
            }
        }

        Spacer(Modifier.height(16.dp))
    }
}

@Composable
private fun ColorChipButton(label: String, argb: Int, onClick: () -> Unit) {
    Row(
        modifier = Modifier
            .clip(RoundedCornerShape(20.dp))
            .border(1.dp, InkoraBorder, RoundedCornerShape(20.dp))
            .clickable(onClick = onClick)
            .padding(horizontal = 10.dp, vertical = 6.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(6.dp)
    ) {
        Box(
            modifier = Modifier
                .size(18.dp)
                .clip(CircleShape)
                .background(Color(argb))
                .border(1.dp, InkoraBorder, CircleShape)
        )
        Text(label, style = MaterialTheme.typography.bodySmall, fontWeight = FontWeight.Medium)
    }
}
