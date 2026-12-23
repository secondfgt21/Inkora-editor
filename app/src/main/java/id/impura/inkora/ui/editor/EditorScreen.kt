package id.impura.inkora.ui.editor

import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.net.Uri
import android.provider.OpenableColumns
import androidx.activity.compose.BackHandler
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.PickVisualMediaRequest
import androidx.activity.result.contract.ActivityResultContracts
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
import androidx.compose.material.icons.filled.AutoFixHigh
import androidx.compose.material.icons.filled.Brush
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.Colorize
import androidx.compose.material.icons.filled.Delete
import androidx.compose.material.icons.filled.FormatAlignCenter
import androidx.compose.material.icons.filled.FormatBold
import androidx.compose.material.icons.filled.FormatItalic
import androidx.compose.material.icons.filled.FormatUnderlined
import androidx.compose.material.icons.filled.Healing
import androidx.compose.material.icons.filled.Science
import androidx.compose.material.icons.filled.TextFields
import androidx.compose.material.icons.filled.Tune
import androidx.compose.material3.AssistChip
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FilterChip
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.NavigationBar
import androidx.compose.material3.NavigationBarItem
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
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import id.impura.inkora.editor.AndroidTextMeasurer
import id.impura.inkora.editor.ArchitectureContracts
import id.impura.inkora.editor.BitmapPngPatchStorage
import id.impura.inkora.editor.BrushMode
import id.impura.inkora.editor.BrushSettings
import id.impura.inkora.editor.BubbleArea
import id.impura.inkora.editor.CanvasPaintOps
import id.impura.inkora.editor.DemoPages
import id.impura.inkora.editor.EditorTool
import id.impura.inkora.editor.HarvestBox
import id.impura.inkora.editor.HarvestRoiResult
import id.impura.inkora.editor.InkoraFontManager
import id.impura.inkora.editor.LastRepairSnapshot
import id.impura.inkora.editor.RepairMaskHelper
import id.impura.inkora.editor.RepairSettings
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
import id.impura.inkora.nativebridge.BubbleKind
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
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.io.File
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
 * Layar utama **Inkora Mobile Editor** (Fase 3A + 3B):
 * Top bar ringkas (Impor, Latihan, Undo/Redo, status + Batal), kanvas 3 lapis,
 * bottom bar (`Bersih`, `Pulihkan`, `Kuas`, `Teks`, `Properti`), dan `Pipet` Loupe 11×11.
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
    val undoManager = remember(context) {
        UndoManager(
            cacheDir = File(context.cacheDir, "inkora_undo"),
            storage = BitmapPngPatchStorage
        )
    }

    var baseBitmap by remember { mutableStateOf(DemoPages.createPracticePage(fontManager)) }
    var maskBitmap by remember {
        mutableStateOf(Bitmap.createBitmap(DemoPages.DEMO_WIDTH, DemoPages.DEMO_HEIGHT, Bitmap.Config.ARGB_8888))
    }
    var bitmapRevision by remember { mutableIntStateOf(0) }
    var maskRevision by remember { mutableIntStateOf(0) }

    var layers by remember { mutableStateOf<List<TextLayer>>(emptyList()) }
    var selectedLayerId by remember { mutableStateOf<String?>(null) }
    var renderedLayers by remember { mutableStateOf<Map<String, RenderedTextBitmap>>(emptyMap()) }

    var activeTool by remember { mutableStateOf(EditorTool.CLEAN) }
    var cleanMode by remember { mutableStateOf(BubbleCleanMode.STANDARD) }
    var cleanOnInsert by remember { mutableStateOf(true) }

    // State Fase 3B: Pulihkan (Smart Repair), Kuas (Cat/Clone Stamp), Pipet (Loupe 11x11)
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

    var showPropertiesSheet by remember { mutableStateOf(false) }
    var colorPickerTarget by remember { mutableStateOf<ColorTarget?>(null) }
    var availableFonts by remember { mutableStateOf(fontManager.availableFamilies()) }

    var undoVersion by remember { mutableIntStateOf(0) }
    var activeJob by remember { mutableStateOf<Job?>(null) }
    var busyMessage by remember { mutableStateOf<String?>(null) }

    DisposableEffect(Unit) {
        onDispose {
            activeJob?.cancel()
            undoManager.clear()
            lastRepairSnapshot?.recycle()
        }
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

    fun applyLayerEdit(updated: TextLayer, coalesceKey: String? = null) {
        val before = layers
        val next = before.map { if (it.id == updated.id) updated else it }
        undoManager.recordLayerChange(before, selectedLayerId, next, selectedLayerId, coalesceKey)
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

    fun loadNewPage(newBitmap: Bitmap, label: String) {
        activeJob?.cancel()
        undoManager.clear()
        lastRepairSnapshot?.recycle()
        lastRepairSnapshot = null
        isPeekingOriginal = false
        baseBitmap = newBitmap
        maskBitmap = Bitmap.createBitmap(newBitmap.width, newBitmap.height, Bitmap.Config.ARGB_8888)
        pendingRepairBox = null
        cloneSource = null
        pickingCloneSource = false
        autoInkPickMode = false
        bitmapRevision++
        maskRevision++
        layers = emptyList()
        selectedLayerId = null
        undoVersion++
        showToast(label)
    }

    // Eksekusi Smart Repair pada ROI `harvest` (margin 100 px, batas 1,9 MP) + Undo lossless + hold-to-peek
    fun runHarvestRepair(box: HarvestBox) {
        if (activeJob?.isActive == true) return
        val bmp = baseBitmap
        val roiRes = RepairMaskHelper.computeHarvestRoi(box, bmp.width, bmp.height)
        when (roiRes) {
            is HarvestRoiResult.Empty -> {
                clearRepairMask()
                showToast("Area seleksi terlalu kecil.")
                return
            }
            is HarvestRoiResult.TooLarge -> {
                clearRepairMask()
                showToast("Area seleksi terlalu besar (> 1,9 MP). Bagi menjadi beberapa bagian lebih kecil.")
                return
            }
            is HarvestRoiResult.Valid -> {
                val roi = roiRes.roi
                val opts = repairSettings
                activeJob = scope.launch {
                    busyMessage = "Memulihkan area (${repairMethodLabel(opts.method)})..."
                    try {
                        val beforeCrop = withContext(Dispatchers.Default) {
                            CanvasPaintOps.copyRoiBitmap(bmp, roi)
                        }
                        val maskCrop = withContext(Dispatchers.Default) {
                            CanvasPaintOps.copyRoiBitmap(maskBitmap, roi)
                        }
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
                                if (res.code == NativeStatus.ERR_CANCELLED) {
                                    showToast("Pemulihan dibatalkan.")
                                } else {
                                    showToast(res.message)
                                }
                            }
                            is EngineResult.Success -> {
                                val repairedPx = res.data.repairedPixels
                                clearRepairMask()
                                if (repairedPx <= 0) {
                                    beforeCrop.recycle()
                                    showToast("Tidak ada area target terdeteksi. Coba mode Seluruh sapuan.")
                                } else {
                                    val capturedBefore = withContext(Dispatchers.IO) {
                                        undoManager.captureBeforeRaster(bmp, roi)
                                    }
                                    withContext(Dispatchers.Default) {
                                        roiBuf.copyFromDirectByteBuffer(roiDirect)
                                        val argb = RgbaBuffer.straightRgbaToArgbInts(roiBuf.bytes)
                                        bmp.setPixels(argb, 0, roi.w, roi.x, roi.y, roi.w, roi.h)
                                    }
                                    if (capturedBefore != null) {
                                        withContext(Dispatchers.IO) {
                                            undoManager.commitRasterChange(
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

    // Ekstrak Auto Ink dari balon yang diketuk lalu tampilkan ke mask #FF345E (siap diedit/Terapkan)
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
                    is EngineResult.Failure -> {
                        if (res.code != NativeStatus.ERR_CANCELLED) showToast(res.message)
                    }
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
                            val box = HarvestBox(
                                b.x.toDouble(),
                                b.y.toDouble(),
                                (b.x + b.w).toDouble(),
                                (b.y + b.h).toDouble()
                            )
                            pendingRepairBox = pendingRepairBox?.merge(box) ?: box
                            autoInkPickMode = false
                            maskRevision++
                            showToast("Auto Ink: ${out.info.inkPixels} px ditandai. Tekan Terapkan untuk pulihkan.")
                        }
                    }
                }
            } finally {
                busyMessage = null
                activeJob = null
            }
        }
    }

    // Commit sapuan Kuas Cat / Clone Stamp (1 sapuan = 1 langkah Undo ROI lossless)
    fun handleBrushStrokeFinished(points: List<Pair<Float, Float>>) {
        if (points.isEmpty() || activeJob?.isActive == true) return
        val bmp = baseBitmap
        val opts = brushSettings
        val blurPad = if (opts.mode == BrushMode.PAINT) ceil(opts.size * 0.4f).toInt() + 4 else 4
        val dirtyRoi = RepairMaskHelper.strokeDirtyRoi(
            points = points,
            radiusPx = opts.size / 2f,
            extraPadPx = blurPad,
            pageW = bmp.width,
            pageH = bmp.height
        ) ?: return

        scope.launch {
            val capturedBefore = withContext(Dispatchers.IO) {
                undoManager.captureBeforeRaster(bmp, dirtyRoi)
            }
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
                    undoManager.commitRasterChange(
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

    // Photo Picker (PickVisualMedia)
    val imagePicker = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.PickVisualMedia()
    ) { uri: Uri? ->
        if (uri == null) return@rememberLauncherForActivityResult
        activeJob?.cancel()
        activeJob = scope.launch {
            busyMessage = "Memuat gambar..."
            val decoded = withContext(Dispatchers.IO) {
                runCatching {
                    val bounds = BitmapFactory.Options().apply { inJustDecodeBounds = true }
                    context.contentResolver.openInputStream(uri)?.use {
                        BitmapFactory.decodeStream(it, null, bounds)
                    }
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
                    val raw = context.contentResolver.openInputStream(uri)?.use {
                        BitmapFactory.decodeStream(it, null, opts)
                    } ?: return@runCatching null
                    if (raw.config == Bitmap.Config.ARGB_8888 && raw.isMutable) {
                        raw
                    } else {
                        raw.copy(Bitmap.Config.ARGB_8888, true).also { raw.recycle() }
                    }
                }.getOrNull()
            }
            busyMessage = null
            activeJob = null
            if (decoded != null) {
                loadNewPage(decoded, "Gambar dimuat (${decoded.width}×${decoded.height})")
            } else {
                showToast("Gagal membuka gambar. Pilih format PNG/JPG/WebP yang valid.")
            }
        }
    }

    // OpenDocument untuk impor font .ttf / .otf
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

    // Aksi ketuk balon pada alat Bersih (Fase 3A — tetap utuh)
    fun handleCleanTap(ix: Double, iy: Double) {
        if (activeJob?.isActive == true) return
        activeJob = scope.launch {
            busyMessage = if (cleanMode == BubbleCleanMode.SMART_REPAIR) {
                "Smart Repair balon..."
            } else {
                "Membersihkan balon..."
            }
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
                            val area = BubbleArea.fromMetadata(meta)
                            val capturedBefore = data.dirtyRoi?.let { roi ->
                                withContext(Dispatchers.IO) { undoManager.captureBeforeRaster(bmp, roi) }
                            }

                            if (data.dirtyRoi != null) {
                                withContext(Dispatchers.Default) {
                                    rgbaBuf.copyFromDirectByteBuffer(direct)
                                    val argb = RgbaBuffer.straightRgbaToArgbInts(rgbaBuf.bytes)
                                    bmp.setPixels(argb, 0, bmp.width, 0, 0, bmp.width, bmp.height)
                                }
                                bitmapRevision++
                            }

                            val keptLayers = if (cleanOnInsert) {
                                beforeLayers.filterNot { area.containsApprox(it.x, it.y) }
                            } else {
                                beforeLayers
                            }

                            val isSystem = meta.kind == BubbleKind.SYSTEM
                            val textColor = when {
                                isSystem -> 0xFFFFFFFF.toInt()
                                meta.prefersLightText -> 0xFFFFFFFF.toInt()
                                else -> 0xFF1B2336.toInt()
                            }
                            val baseLayer = TextLayer(
                                text = "Teks baru",
                                x = meta.x,
                                y = meta.y,
                                w = meta.w * 0.76,
                                colorArgb = textColor,
                                stroke = isSystem,
                                strokeColorArgb = if (isSystem) 0xFF121429.toInt() else 0xFFFFFFFF.toInt(),
                                strokeSize = 3,
                                kind = meta.kind,
                                bubble = area
                            )
                            val fitted = withContext(Dispatchers.Default) {
                                val f = TypesetEngine.fitText(baseLayer, area, measurer) ?: baseLayer
                                if (isSystem) f.copy(strokeSize = (f.size * 0.1).roundToInt().coerceAtLeast(2)) else f
                            }

                            val nextLayers = keptLayers + fitted
                            if (capturedBefore != null) {
                                withContext(Dispatchers.IO) {
                                    undoManager.commitRasterChange(
                                        imageAfter = bmp,
                                        capturedBefore = capturedBefore,
                                        beforeLayers = beforeLayers,
                                        beforeSelectedId = beforeSel,
                                        afterLayers = nextLayers,
                                        afterSelectedId = fitted.id
                                    )
                                }
                            } else {
                                undoManager.recordLayerChange(beforeLayers, beforeSel, nextLayers, fitted.id)
                            }
                            layers = nextLayers
                            selectedLayerId = fitted.id
                            activeTool = EditorTool.SELECT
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

    // Penanganan tombol Back rapi
    BackHandler(
        enabled = colorPickerTarget != null ||
            showPropertiesSheet ||
            showRepairOptionsSheet ||
            showBrushOptionsSheet ||
            activeTool == EditorTool.EYEDROPPER ||
            pendingRepairBox != null ||
            selectedLayerId != null ||
            activeTool != EditorTool.SELECT
    ) {
        when {
            colorPickerTarget != null -> colorPickerTarget = null
            showPropertiesSheet -> showPropertiesSheet = false
            showRepairOptionsSheet -> showRepairOptionsSheet = false
            showBrushOptionsSheet -> showBrushOptionsSheet = false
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
    val canUndo = remember(undoVersion) { undoManager.canUndo }
    val canRedo = remember(undoVersion) { undoManager.canRedo }

    Scaffold(
        modifier = Modifier.fillMaxSize(),
        snackbarHost = { SnackbarHost(snackbarHostState) },
        topBar = {
            Surface(tonalElevation = 2.dp, shadowElevation = 2.dp, color = Color.White) {
                Column(modifier = Modifier.fillMaxWidth().statusBarsPadding()) {
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(horizontal = 8.dp, vertical = 6.dp),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.SpaceBetween
                    ) {
                        Row(verticalAlignment = Alignment.CenterVertically) {
                            Text(
                                text = "Inkora",
                                style = MaterialTheme.typography.titleMedium,
                                color = InkoraBlue,
                                modifier = Modifier.padding(horizontal = 8.dp)
                            )
                            TextButton(
                                onClick = {
                                    imagePicker.launch(
                                        PickVisualMediaRequest(ActivityResultContracts.PickVisualMedia.ImageOnly)
                                    )
                                }
                            ) {
                                Icon(Icons.Default.AddPhotoAlternate, contentDescription = null, modifier = Modifier.size(18.dp))
                                Spacer(Modifier.width(4.dp))
                                Text("Impor")
                            }
                            TextButton(
                                onClick = {
                                    val demo = DemoPages.createPracticePage(fontManager)
                                    loadNewPage(demo, "Halaman Latihan Multi V5 dimuat.")
                                }
                            ) {
                                Icon(Icons.Default.Science, contentDescription = null, modifier = Modifier.size(18.dp))
                                Spacer(Modifier.width(4.dp))
                                Text("Latihan")
                            }
                        }

                        Row(verticalAlignment = Alignment.CenterVertically) {
                            IconButton(
                                enabled = canUndo && busyMessage == null,
                                onClick = {
                                    val res = undoManager.undo(baseBitmap) ?: return@IconButton
                                    layers = res.layers
                                    selectedLayerId = res.selectedLayerId
                                    if (res.rasterChanged) bitmapRevision++
                                    undoVersion++
                                }
                            ) {
                                Icon(Icons.AutoMirrored.Filled.Undo, contentDescription = "Urungkan")
                            }
                            IconButton(
                                enabled = canRedo && busyMessage == null,
                                onClick = {
                                    val res = undoManager.redo(baseBitmap) ?: return@IconButton
                                    layers = res.layers
                                    selectedLayerId = res.selectedLayerId
                                    if (res.rasterChanged) bitmapRevision++
                                    undoVersion++
                                }
                            ) {
                                Icon(Icons.AutoMirrored.Filled.Redo, contentDescription = "Ulangi")
                            }
                        }
                    }

                    // Bar kontekstual sesuai alat aktif
                    when (activeTool) {
                        EditorTool.CLEAN -> {
                            Row(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .background(InkoraShade)
                                    .padding(horizontal = 12.dp, vertical = 4.dp),
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.spacedBy(8.dp)
                            ) {
                                FilterChip(
                                    selected = cleanMode == BubbleCleanMode.STANDARD,
                                    onClick = { cleanMode = BubbleCleanMode.STANDARD },
                                    label = { Text("Standar") }
                                )
                                FilterChip(
                                    selected = cleanMode == BubbleCleanMode.SMART_REPAIR,
                                    onClick = { cleanMode = BubbleCleanMode.SMART_REPAIR },
                                    label = { Text("Smart Repair") }
                                )
                                Spacer(Modifier.weight(1f))
                                FilterChip(
                                    selected = cleanOnInsert,
                                    onClick = { cleanOnInsert = !cleanOnInsert },
                                    label = { Text("Timpa teks") }
                                )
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
        },
        bottomBar = {
            NavigationBar(
                containerColor = Color.White,
                modifier = Modifier.navigationBarsPadding()
            ) {
                NavigationBarItem(
                    selected = activeTool == EditorTool.CLEAN,
                    onClick = { activeTool = EditorTool.CLEAN },
                    icon = { Icon(Icons.Default.AutoFixHigh, contentDescription = "Bersih") },
                    label = { Text("Bersih") }
                )
                NavigationBarItem(
                    selected = activeTool == EditorTool.REPAIR,
                    onClick = { activeTool = EditorTool.REPAIR },
                    icon = { Icon(Icons.Default.Healing, contentDescription = "Pulihkan") },
                    label = { Text("Pulihkan") }
                )
                NavigationBarItem(
                    selected = activeTool == EditorTool.BRUSH,
                    onClick = { activeTool = EditorTool.BRUSH },
                    icon = { Icon(Icons.Default.Brush, contentDescription = "Kuas") },
                    label = { Text("Kuas") }
                )
                NavigationBarItem(
                    selected = activeTool == EditorTool.TEXT,
                    onClick = { activeTool = EditorTool.TEXT },
                    icon = { Icon(Icons.Default.TextFields, contentDescription = "Teks") },
                    label = { Text("Teks") }
                )
                NavigationBarItem(
                    selected = showPropertiesSheet,
                    onClick = {
                        if (selectedLayer != null) {
                            showPropertiesSheet = true
                        } else {
                            showToast("Pilih atau tambah layer teks terlebih dahulu.")
                        }
                    },
                    icon = { Icon(Icons.Default.Tune, contentDescription = "Properti") },
                    label = { Text("Properti") }
                )
            }
        }
    ) { innerPadding ->
        Box(
            modifier = Modifier
                .fillMaxSize()
                .padding(innerPadding)
        ) {
            EditorCanvas(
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
                textRenderer = textRenderer,
                onSelectLayer = { id ->
                    selectedLayerId = id
                    if (id != null) activeTool = EditorTool.SELECT
                },
                onCleanTap = ::handleCleanTap,
                onAddTextTap = { ix, iy ->
                    val before = layers
                    val beforeSel = selectedLayerId
                    val newLayer = TextLayer(text = "Teks baru", x = ix, y = iy)
                    val next = before + newLayer
                    undoManager.recordLayerChange(before, beforeSel, next, newLayer.id)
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
                        if (repairSettings.combineStrokes) {
                            pendingRepairBox = merged
                        } else {
                            pendingRepairBox = merged
                            runHarvestRepair(merged)
                        }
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
                    if (!repairSettings.combineStrokes) {
                        runHarvestRepair(merged)
                    }
                },
                onAutoInkTap = ::handleAutoInkTap,
                onPickCloneSource = { sx, sy ->
                    cloneSource = sx to sy
                    pickingCloneSource = false
                    showToast("Titik sumber kloning diatur (${sx.roundToInt()}, ${sy.roundToInt()}).")
                },
                onBrushStrokeFinished = ::handleBrushStrokeFinished,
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
                onUpdateLayerLive = { updated, coalesceKey ->
                    applyLayerEdit(updated, coalesceKey)
                },
                onRequestReflow = { id ->
                    val target = layers.firstOrNull { it.id == id } ?: return@EditorCanvas
                    val reflowed = TypesetEngine.reflow(target, measurer)
                    applyLayerEdit(reflowed, "resize_$id")
                }
            )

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

    // Sheet Opsi Pulihkan (Smart Repair)
    if (showRepairOptionsSheet) {
        RepairOptionsSheet(
            settings = repairSettings,
            hasPendingMask = pendingRepairBox != null,
            onSettingsChange = { repairSettings = it },
            onApplyRepair = { pendingRepairBox?.let(::runHarvestRepair) },
            onDismiss = { showRepairOptionsSheet = false }
        )
    }

    // Sheet Opsi Kuas
    if (showBrushOptionsSheet) {
        BrushOptionsSheet(
            settings = brushSettings,
            onSettingsChange = { brushSettings = it },
            onOpenColorPicker = { colorPickerTarget = ColorTarget.BRUSH },
            onPickEyedropper = { startEyedropper(ColorTarget.BRUSH, fromProperties = false) },
            onDismiss = { showBrushOptionsSheet = false }
        )
    }

    // Sheet Properti Tipografi
    if (showPropertiesSheet && selectedLayer != null) {
        ModalBottomSheet(onDismissRequest = { showPropertiesSheet = false }) {
            TextPropertiesSheetContent(
                layer = selectedLayer,
                fonts = availableFonts,
                onUpdate = { next, key -> applyLayerEdit(next, key) },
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
                    undoManager.recordLayerChange(before, selectedLayer.id, next, null)
                    layers = next
                    selectedLayerId = null
                    showPropertiesSheet = false
                    undoVersion++
                }
            )
        }
    }

    // Sheet Pemilih Warna (terhubung ke Pipet 11×11!)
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

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun TextPropertiesSheetContent(
    layer: TextLayer,
    fonts: List<String>,
    onUpdate: (TextLayer, coalesceKey: String?) -> Unit,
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
            onValueChange = { txt -> onUpdate(layer.copy(text = txt, rows = null), "text_${layer.id}") },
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
            onValueChange = { onUpdate(layer.copy(size = it.roundToInt(), rows = null), "size_${layer.id}") },
            valueRange = 8f..120f
        )

        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.spacedBy(6.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            FilterChip(
                selected = layer.bold,
                onClick = { onUpdate(layer.copy(bold = !layer.bold, rows = null), null) },
                label = { Icon(Icons.Default.FormatBold, contentDescription = "Tebal", modifier = Modifier.size(18.dp)) }
            )
            FilterChip(
                selected = layer.italic,
                onClick = { onUpdate(layer.copy(italic = !layer.italic, rows = null), null) },
                label = { Icon(Icons.Default.FormatItalic, contentDescription = "Miring", modifier = Modifier.size(18.dp)) }
            )
            FilterChip(
                selected = layer.underline,
                onClick = { onUpdate(layer.copy(underline = !layer.underline), null) },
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
                    onClick = { onUpdate(layer.copy(align = mode), null) },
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
            onValueChange = { onUpdate(layer.copy(leading = it.roundToInt()), "lead_${layer.id}") },
            valueRange = 80f..180f
        )
        Slider(
            value = layer.tracking.toFloat(),
            onValueChange = { onUpdate(layer.copy(tracking = it.roundToInt(), rows = null), "track_${layer.id}") },
            valueRange = -10f..40f
        )
        Slider(
            value = layer.opacity.toFloat(),
            onValueChange = { onUpdate(layer.copy(opacity = it.roundToInt()), "opac_${layer.id}") },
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
                Switch(checked = layer.gradient, onCheckedChange = { onUpdate(layer.copy(gradient = it), null) })
            }
            if (layer.gradient) {
                ColorChipButton("Akhir", layer.gradientToArgb) { onOpenColorPicker(ColorTarget.FILL_GRADIENT) }
            }
        }

        Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(12.dp)) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Text("Stroke", style = MaterialTheme.typography.bodySmall)
                Spacer(Modifier.width(6.dp))
                Switch(checked = layer.stroke, onCheckedChange = { onUpdate(layer.copy(stroke = it), null) })
            }
            if (layer.stroke) {
                ColorChipButton("Tepi", layer.strokeColorArgb) { onOpenColorPicker(ColorTarget.STROKE) }
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Text("Gradasi", style = MaterialTheme.typography.bodySmall)
                    Spacer(Modifier.width(4.dp))
                    Switch(checked = layer.strokeGradient, onCheckedChange = { onUpdate(layer.copy(strokeGradient = it), null) })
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
                onValueChange = { onUpdate(layer.copy(strokeSize = it.roundToInt()), "stroke_${layer.id}") },
                valueRange = 1f..20f
            )
        }

        Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(12.dp)) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Text("Bayangan", style = MaterialTheme.typography.bodySmall)
                Spacer(Modifier.width(6.dp))
                Switch(checked = layer.shadow, onCheckedChange = { onUpdate(layer.copy(shadow = it), null) })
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
                    onClick = { onUpdate(layer.copy(warp = kind), null) },
                    label = { Text(warpLabelIndonesian(kind)) }
                )
            }
        }
        if (layer.warp != WarpKind.NONE) {
            Text("Lengkungan: ${layer.bend}%", style = MaterialTheme.typography.bodySmall)
            Slider(
                value = layer.bend.toFloat(),
                onValueChange = { onUpdate(layer.copy(bend = it.roundToInt()), "bend_${layer.id}") },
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
                    onUpdate(layer.copy(quad = if (on) TextLayer.defaultQuad() else null), null)
                }
            )
        }
        if (layer.quad != null) {
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                AssistChip(
                    onClick = {
                        onUpdate(layer.copy(quad = doubleArrayOf(-0.5, -0.27, 0.5, -0.65, 0.5, 0.65, -0.5, 0.27)), null)
                    },
                    label = { Text("Kiri") }
                )
                AssistChip(
                    onClick = {
                        onUpdate(layer.copy(quad = doubleArrayOf(-0.32, -0.58, 0.32, -0.58, 0.6, 0.58, -0.6, 0.58)), null)
                    },
                    label = { Text("Atas") }
                )
                AssistChip(
                    onClick = {
                        onUpdate(layer.copy(quad = doubleArrayOf(-0.5, -0.65, 0.5, -0.27, 0.5, 0.27, -0.5, 0.65)), null)
                    },
                    label = { Text("Kanan") }
                )
                AssistChip(
                    onClick = { onUpdate(layer.copy(quad = TextLayer.defaultQuad()), null) },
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
