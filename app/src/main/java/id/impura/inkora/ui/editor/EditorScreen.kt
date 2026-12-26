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
import id.impura.inkora.editor.RemoteVersionInfo
import id.impura.inkora.editor.UpdateCheckResult
import id.impura.inkora.ai.LamaInpaintEngine
import id.impura.inkora.ai.LamaModelManager
import id.impura.inkora.ai.LamaModelStatus
import id.impura.inkora.editor.BatchProcessOutcome
import id.impura.inkora.editor.BrushMode
import id.impura.inkora.editor.BrushSettings
import id.impura.inkora.editor.BubbleStyleStore
import id.impura.inkora.editor.CanvasPaintOps
import id.impura.inkora.editor.CloneStampMath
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
import id.impura.inkora.editor.LayerBlendMode
import id.impura.inkora.editor.ManualPendingScript
import id.impura.inkora.editor.MultiPickMode
import id.impura.inkora.editor.MultiRegionManager
import id.impura.inkora.editor.MultiSettings
import id.impura.inkora.editor.PageManager
import id.impura.inkora.editor.PanelLayer
import id.impura.inkora.editor.ProjectPageSnapshot
import id.impura.inkora.editor.ProjectSnapshot
import id.impura.inkora.editor.ProjectStorage
import id.impura.inkora.editor.QueuedRegion
import id.impura.inkora.editor.RepairEngineMode
import id.impura.inkora.editor.RepairMaskHelper
import id.impura.inkora.editor.RepairSettings
import id.impura.inkora.editor.ScriptEntryKind
import id.impura.inkora.editor.ScriptParser
import id.impura.inkora.editor.ScriptQueueState
import id.impura.inkora.editor.TextAlignMode
import id.impura.inkora.editor.TextEffectLimits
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
import id.impura.inkora.nativebridge.RoiRectDto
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
import kotlin.math.floor
import kotlin.math.max
import kotlin.math.min
import kotlin.math.roundToInt

private enum class ColorTarget(val title: String) {
    FILL("Warna Teks"),
    FILL_GRADIENT_MID("Gradasi Teks (Tengah)"),
    FILL_GRADIENT("Gradasi Teks (Akhir)"),
    STROKE("Warna Garis Tepi (Stroke 1)"),
    STROKE_GRADIENT("Gradasi Tepi (Akhir)"),
    STROKE2("Warna Tepi Luar (Stroke 2)"),
    GLOW("Warna Outer Glow"),
    EXTRUDE("Warna 3D Extrude"),
    SHADOW("Warna Bayangan"),
    BRUSH("Warna Kuas"),
    COLOR_KEY("Warna Huruf (Kunci Warna)"),
    PANEL_TOP("Warna Atas Panel"),
    PANEL_BOTTOM("Warna Bawah Panel"),
    PANEL_BORDER("Warna Bingkai Panel"),
    PANEL_GLOW("Warna Glow Panel")
}

private enum class TextPropSubTab(val label: String) {
    BASIC("Dasar"),
    EFFECTS("Efek"),
    SHAPE("Bentuk")
}

/**
 * Layar utama **Inkora Mobile Editor** (Engine V2):
 * - Top bar: Impor, switcher Multi-Halaman (`Hal 1/N` + Prev/Next), Undo/Redo per halaman
 * - Kanvas 4 lapis (`base`, `panels`, `mask`, `ink`) + nomor antrean Multi + Loupe 11×11 + Clone Ghost Preview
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
    var panels by remember { mutableStateOf<List<PanelLayer>>(emptyList()) }
    var selectedPanelId by remember { mutableStateOf<String?>(null) }
    var multiQueue by remember { mutableStateOf<List<QueuedRegion>>(emptyList()) }
    var renderedLayers by remember { mutableStateOf<Map<String, RenderedTextBitmap>>(emptyMap()) }
    var renderedPanels by remember { mutableStateOf<Map<String, RenderedPanelBitmap>>(emptyMap()) }

    var activeTool by remember { mutableStateOf(EditorTool.CLEAN) }
    var cleanMode by remember { mutableStateOf(BubbleCleanMode.STANDARD) }
    var cleanOnInsert by remember { mutableStateOf(true) }

    // State Fase 3B & Engine V2
    var repairSettings by remember { mutableStateOf(RepairSettings()) }
    var pendingRepairBox by remember { mutableStateOf<HarvestBox?>(null) }
    var autoInkPickMode by remember { mutableStateOf(false) }
    var lastRepairSnapshot by remember { mutableStateOf<LastRepairSnapshot?>(null) }
    var isPeekingOriginal by remember { mutableStateOf(false) }
    var showRepairOptionsSheet by remember { mutableStateOf(false) }

    var brushSettings by remember { mutableStateOf(BrushSettings()) }
    var cloneSource by remember { mutableStateOf<Pair<Float, Float>?>(null) }
    var cloneAlignedAnchor by remember { mutableStateOf<Pair<Float, Float>?>(null) }
    var pickingCloneSource by remember { mutableStateOf(false) }
    var showBrushOptionsSheet by remember { mutableStateOf(false) }

    var eyedropperTarget by remember { mutableStateOf<ColorTarget?>(null) }
    var toolBeforeEyedropper by remember { mutableStateOf(EditorTool.BRUSH) }
    var reopenPropertiesAfterEyedropper by remember { mutableStateOf(false) }
    var reopenPanelPropertiesAfterEyedropper by remember { mutableStateOf(false) }

    // State Fase 3C: Multi, Naskah, Gaya balon, Multi-Halaman
    var multiSettings by remember { mutableStateOf(MultiSettings()) }
    var panOverrideMode by remember { mutableStateOf(false) }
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

    // State Model AI Offline (LaMa ONNX)
    var lamaModelInfo by remember { mutableStateOf(LamaModelManager.getModelInfo(context)) }
    var showLamaModelDialog by remember { mutableStateOf(false) }
    var lamaDialogFromRepair by remember { mutableStateOf(true) }
    var isDownloadingLama by remember { mutableStateOf(false) }
    var lamaDownloadPercent by remember { mutableIntStateOf(0) }
    var lamaDownloadedBytes by remember { mutableStateOf(0L) }
    var lamaTotalBytes by remember { mutableStateOf(LamaModelManager.DEFAULT_MODEL_SIZE_BYTES) }
    var lamaDialogError by remember { mutableStateOf<String?>(null) }
    var lamaDownloadJob by remember { mutableStateOf<Job?>(null) }

    var showPropertiesSheet by remember { mutableStateOf(false) }
    var showPanelPropertiesSheet by remember { mutableStateOf(false) }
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

    // Muat paket 14 preset Ainz sekali saja secara otomatis tanpa menimpa preset pribadi pengguna
    LaunchedEffect(styleStore) {
        val prefs = context.getSharedPreferences("inkora_presets_prefs", android.content.Context.MODE_PRIVATE)
        if (!prefs.getBoolean("ainz_preset_v1_loaded", false)) {
            val loaded = withContext(Dispatchers.IO) {
                runCatching {
                    context.assets.open("presets/ainz-styles.json").bufferedReader().use { it.readText() }
                }.mapCatching { raw ->
                    styleStore.mergePresetPack(raw).getOrThrow()
                }
            }
            if (loaded.isSuccess) {
                prefs.edit().putBoolean("ainz_preset_v1_loaded", true).apply()
                styleStoreRevision++
            }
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

    fun syncPageNow() {
        pageManager.syncActiveState(layers, selectedLayerId, multiQueue, panels, selectedPanelId)
    }

    // Sinkronkan state halaman aktif ke PageManager setiap kali berubah
    LaunchedEffect(layers, selectedLayerId, multiQueue, panels, selectedPanelId) {
        syncPageNow()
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

    LaunchedEffect(panels) {
        val updated = LinkedHashMap<String, RenderedPanelBitmap>()
        for (panel in panels) {
            if (!panel.visible) continue
            val rendered = withContext(Dispatchers.Default) {
                PanelRenderer.renderPanel(panel)
            }
            if (rendered != null) {
                updated[panel.id] = rendered
            }
        }
        renderedPanels = updated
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
        cloneAlignedAnchor = null
        pickingCloneSource = false

        currentPageRec = rec
        pageCount = pageManager.pageCount
        pageIndex = pageManager.activeIndex
        val bmp = rec.ensureLoadedBitmap()
        baseBitmap = bmp
        maskBitmap = Bitmap.createBitmap(bmp.width, bmp.height, Bitmap.Config.ARGB_8888)
        layers = rec.layers
        selectedLayerId = rec.selectedLayerId
        panels = rec.panels
        selectedPanelId = rec.selectedPanelId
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
        activeUndoManager.recordLayerChange(
            beforeLayers = before,
            beforeSelectedId = selectedLayerId,
            afterLayers = next,
            afterSelectedId = selectedLayerId,
            coalesceKey = coalesceKey,
            beforePanels = panels,
            beforeSelectedPanelId = selectedPanelId
        )
        layers = next
        undoVersion++
    }

    fun applyPanelEdit(updated: PanelLayer, coalesceKey: String? = null) {
        val beforeP = panels
        val nextP = beforeP.map { if (it.id == updated.id) updated else it }
        activeUndoManager.recordLayerChange(
            beforeLayers = layers,
            beforeSelectedId = selectedLayerId,
            afterLayers = layers,
            afterSelectedId = selectedLayerId,
            coalesceKey = coalesceKey,
            beforePanels = beforeP,
            beforeSelectedPanelId = selectedPanelId,
            afterPanels = nextP,
            afterSelectedPanelId = selectedPanelId
        )
        panels = nextP
        undoVersion++
    }

    /**
     * Membuat `PanelLayer` vektor baru (`Rebuild Panel Sistem`) di bawah teks:
     * bila ada `pendingRepairBox` atau `lastRepairSnapshot`, pakai ukuran area tersebut;
     * otomatis menyampel warna atas & bawah dari `baseBitmap` sebagai gradasi awal.
     */
    fun createSystemPanelFromContext() {
        val bmp = baseBitmap
        val box = pendingRepairBox
        val snapRoi = lastRepairSnapshot?.roi
        val coords = when {
            box != null && (box.maxX - box.minX) >= 24.0 && (box.maxY - box.minY) >= 24.0 -> {
                val w = (box.maxX - box.minX).coerceIn(48.0, bmp.width.toDouble())
                val h = (box.maxY - box.minY).coerceIn(36.0, bmp.height.toDouble())
                doubleArrayOf((box.minX + box.maxX) * 0.5, (box.minY + box.maxY) * 0.5, w, h)
            }
            snapRoi != null && snapRoi.w >= 40 && snapRoi.h >= 36 -> {
                val w = (snapRoi.w * 0.72).coerceIn(60.0, bmp.width.toDouble())
                val h = (snapRoi.h * 0.65).coerceIn(40.0, bmp.height.toDouble())
                doubleArrayOf(snapRoi.x + snapRoi.w * 0.5, snapRoi.y + snapRoi.h * 0.5, w, h)
            }
            else -> {
                val w = (bmp.width * 0.64).coerceIn(120.0, 620.0)
                val h = (bmp.height * 0.18).coerceIn(80.0, 340.0)
                doubleArrayOf(bmp.width * 0.5, bmp.height * 0.5, w, h)
            }
        }
        val cx = coords[0]
        val cy = coords[1]
        val pw = coords[2]
        val ph = coords[3]
        val (topArgb, botArgb) = PanelRenderer.sampleBackdropGradient(bmp, cx, cy, pw, ph)
        val newPanel = PanelLayer(
            x = cx,
            y = cy,
            w = pw,
            h = ph,
            colorTopArgb = topArgb,
            colorBottomArgb = botArgb
        )
        val beforeP = panels
        val nextP = beforeP + newPanel
        activeUndoManager.recordLayerChange(
            beforeLayers = layers,
            beforeSelectedId = selectedLayerId,
            afterLayers = layers,
            afterSelectedId = null,
            beforePanels = beforeP,
            beforeSelectedPanelId = selectedPanelId,
            afterPanels = nextP,
            afterSelectedPanelId = newPanel.id
        )
        panels = nextP
        selectedLayerId = null
        selectedPanelId = newPanel.id
        activeTool = EditorTool.SELECT
        showPanelPropertiesSheet = true
        undoVersion++
        showToast("Panel sistem dibuat. Tarik sudut untuk menyesuaikan.")
    }

    fun applyColorToTarget(target: ColorTarget, argb: Int) {
        when (target) {
            ColorTarget.BRUSH -> {
                brushSettings = brushSettings.copy(colorArgb = argb)
                return
            }
            ColorTarget.COLOR_KEY -> {
                repairSettings = repairSettings.copy(colorKeyArgb = argb, colorKeyMode = true)
                return
            }
            ColorTarget.PANEL_TOP, ColorTarget.PANEL_BOTTOM, ColorTarget.PANEL_BORDER, ColorTarget.PANEL_GLOW -> {
                val p = panels.firstOrNull { it.id == selectedPanelId } ?: return
                val nextP = when (target) {
                    ColorTarget.PANEL_TOP -> p.copy(colorTopArgb = argb)
                    ColorTarget.PANEL_BOTTOM -> p.copy(colorBottomArgb = argb)
                    ColorTarget.PANEL_BORDER -> p.copy(borderColorArgb = argb)
                    ColorTarget.PANEL_GLOW -> p.copy(glowColorArgb = argb)
                    else -> p
                }
                applyPanelEdit(nextP)
                return
            }
            else -> Unit
        }
        val sel = layers.firstOrNull { it.id == selectedLayerId } ?: return
        val updated = when (target) {
            ColorTarget.FILL -> sel.copy(colorArgb = argb)
            ColorTarget.FILL_GRADIENT_MID -> sel.copy(gradientMidArgb = argb)
            ColorTarget.FILL_GRADIENT -> sel.copy(gradientToArgb = argb)
            ColorTarget.STROKE -> sel.copy(strokeColorArgb = argb)
            ColorTarget.STROKE_GRADIENT -> sel.copy(strokeGradientToArgb = argb)
            ColorTarget.STROKE2 -> sel.copy(stroke2ColorArgb = argb)
            ColorTarget.GLOW -> sel.copy(glowColorArgb = argb)
            ColorTarget.EXTRUDE -> sel.copy(extrudeColorArgb = argb)
            ColorTarget.SHADOW -> sel.copy(shadowColorArgb = (0x99 shl 24) or (argb and 0x00FFFFFF))
            else -> sel
        }
        applyLayerEdit(updated)
    }

    fun startEyedropper(target: ColorTarget, fromProperties: Boolean, fromPanelProperties: Boolean = false) {
        eyedropperTarget = target
        toolBeforeEyedropper = if (activeTool == EditorTool.EYEDROPPER) toolBeforeEyedropper else activeTool
        reopenPropertiesAfterEyedropper = fromProperties
        reopenPanelPropertiesAfterEyedropper = fromPanelProperties
        showPropertiesSheet = false
        showPanelPropertiesSheet = false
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
        val curPanels = panels
        val curSelPanel = selectedPanelId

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
                    onRollback = { },
                    matchSmallToRemainingBalloons = matchSmallToRemaining
                )

                when (outcome) {
                    is BatchProcessOutcome.Failure -> {
                        showToast(outcome.message)
                        if (withText && scriptQueue.remainingCount == 0) {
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
                                    afterSelectedId = outcome.nextSelectedId,
                                    beforePanels = curPanels,
                                    beforeSelectedPanelId = curSelPanel
                                )
                            }
                        } else {
                            activeUndoManager.recordLayerChange(
                                beforeLayers = beforeLayers,
                                beforeSelectedId = beforeSel,
                                afterLayers = outcome.nextLayers,
                                afterSelectedId = outcome.nextSelectedId,
                                beforePanels = curPanels,
                                beforeSelectedPanelId = curSelPanel
                            )
                        }
                        layers = outcome.nextLayers
                        selectedLayerId = outcome.nextSelectedId
                        if (withText && outcome.consumedScriptLines > 0) {
                            scriptQueue = scriptQueue.advanceBy(outcome.consumedScriptLines)
                        }
                        if (outcome.manualPending.isNotEmpty()) {
                            manualScriptPending = manualScriptPending + outcome.manualPending
                        }
                        multiQueue = emptyList()
                        activeTool = EditorTool.SELECT
                        undoVersion++
                        showToast(
                            if (withText) {
                                val placedCount = (outcome.nextLayers.size - beforeLayers.size).coerceAtLeast(0)
                                buildString {
                                    append("Isi Naskah selesai: $placedCount balon terisi")
                                    if (outcome.manualPending.isNotEmpty()) {
                                        append(", ${outcome.manualPending.size} perlu dipasang manual")
                                    }
                                    append(".")
                                }
                            } else {
                                "${outcome.cleanedCount} balon dibersihkan."
                            }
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
        activeUndoManager.recordLayerChange(
            beforeLayers = before,
            beforeSelectedId = selectedLayerId,
            afterLayers = updated,
            afterSelectedId = selectedLayerId,
            beforePanels = panels,
            beforeSelectedPanelId = selectedPanelId
        )
        layers = updated
        undoVersion++
        showToast("$count layer balon dirapikan ulang.")
    }

    // --- Fase 3B & Engine V2: Smart Repair (`Standar | Panel Gradasi | Smart+`), Auto Ink Lokal, Kunci Warna, Morfologi, Kuas ---

    fun runHarvestRepair(box: HarvestBox) {
        if (activeJob?.isActive == true) return
        val bmp = baseBitmap
        val opts = repairSettings

        if (opts.engineMode == RepairEngineMode.AI_LAMA) {
            val modelFile = LamaModelManager.getModelFile(context)
            if (LamaModelManager.evaluateModelStatus(modelFile, isDownloadingLama) != LamaModelStatus.READY) {
                lamaDialogFromRepair = true
                lamaDialogError = null
                showLamaModelDialog = true
                return
            }
            val curPanels = panels
            val curSelPanel = selectedPanelId
            activeJob = scope.launch {
                busyMessage = "Memproses AI LaMa..."
                try {
                    val res = LamaInpaintEngine.inpaintMaskedRegion(
                        baseBitmap = bmp,
                        maskBitmap = maskBitmap,
                        modelFile = modelFile,
                        onStage = { stage -> busyMessage = stage }
                    )
                    res.onFailure { err ->
                        showToast(err.message ?: "Gagal menjalankan AI LaMa.")
                    }.onSuccess { out ->
                        val roi = out.dirtyRoi
                        val beforeCrop = withContext(Dispatchers.Default) { CanvasPaintOps.copyRoiBitmap(bmp, roi) }
                        val capturedBefore = withContext(Dispatchers.IO) {
                            activeUndoManager.captureBeforeRaster(bmp, roi)
                        }
                        withContext(Dispatchers.Default) {
                            val px = IntArray(roi.w * roi.h)
                            out.bitmap.getPixels(px, 0, roi.w, roi.x, roi.y, roi.w, roi.h)
                            bmp.setPixels(px, 0, roi.w, roi.x, roi.y, roi.w, roi.h)
                            out.bitmap.recycle()
                        }
                        clearRepairMask()
                        if (capturedBefore != null) {
                            withContext(Dispatchers.IO) {
                                activeUndoManager.commitRasterChange(
                                    imageAfter = bmp,
                                    capturedBefore = capturedBefore,
                                    beforeLayers = layers,
                                    beforeSelectedId = selectedLayerId,
                                    afterLayers = layers,
                                    afterSelectedId = selectedLayerId,
                                    beforePanels = curPanels,
                                    beforeSelectedPanelId = curSelPanel
                                )
                            }
                        }
                        lastRepairSnapshot?.recycle()
                        lastRepairSnapshot = LastRepairSnapshot(roi, beforeCrop)
                        bitmapRevision++
                        undoVersion++
                        showToast("AI LaMa selesai (${out.maskedPixels} px dipulihkan).")
                    }
                } finally {
                    busyMessage = null
                    activeJob = null
                }
            }
            return
        }

        val marginPx = if (opts.engineMode == RepairEngineMode.GRADIENT_PANEL) 28 else RepairMaskHelper.DEFAULT_HARVEST_MARGIN_PX
        val roiRes = RepairMaskHelper.computeHarvestRoi(box, bmp.width, bmp.height, margin = marginPx)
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
                val curPanels = panels
                val curSelPanel = selectedPanelId
                activeJob = scope.launch {
                    busyMessage = when (opts.engineMode) {
                        RepairEngineMode.STANDARD -> "Memulihkan area (${repairMethodLabel(opts.method)})..."
                        RepairEngineMode.GRADIENT_PANEL -> "Membersihkan panel gradasi 2D..."
                        RepairEngineMode.SMART_PLUS -> "Memulihkan area (Smart+ multi-skala)..."
                        RepairEngineMode.AI_LAMA -> "Memproses AI LaMa..."
                    }
                    try {
                        val beforeCrop = withContext(Dispatchers.Default) { CanvasPaintOps.copyRoiBitmap(bmp, roi) }
                        val maskCrop = withContext(Dispatchers.Default) { CanvasPaintOps.copyRoiBitmap(maskBitmap, roi) }
                        val roiBuf = withContext(Dispatchers.Default) { RgbaBuffer.fromBitmap(beforeCrop) }
                        val maskBuf = withContext(Dispatchers.Default) { RgbaBuffer.fromBitmap(maskCrop) }
                        maskCrop.recycle()

                        val roiDirect = withContext(Dispatchers.Default) { roiBuf.toDirectByteBuffer() }
                        val maskDirect = withContext(Dispatchers.Default) { maskBuf.toDirectByteBuffer() }

                        val res = when (opts.engineMode) {
                            RepairEngineMode.STANDARD -> engine.repairRoi(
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
                            RepairEngineMode.GRADIENT_PANEL -> engine.cleanGradientPanel(
                                roiDirect = roiDirect,
                                maskDirect = maskDirect,
                                roiW = roi.w,
                                roiH = roi.h,
                                protectFrame = opts.protectFrame,
                                maxIters = 115
                            )
                            RepairEngineMode.SMART_PLUS, RepairEngineMode.AI_LAMA -> engine.smartRepairAdvanced(
                                roiDirect = roiDirect,
                                maskDirect = maskDirect,
                                roiW = roi.w,
                                roiH = roi.h,
                                mode = opts.mode,
                                threshold = opts.threshold,
                                spread = opts.spread,
                                seal = opts.seal,
                                searchRadius = opts.searchRadius,
                                directionAngleDeg = opts.directionLine?.angleDeg,
                                featherPx = opts.featherPx,
                                protectFrame = opts.protectFrame,
                                refCanvasW = bmp.width
                            )
                        }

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
                                                afterSelectedId = selectedLayerId,
                                                beforePanels = curPanels,
                                                beforeSelectedPanelId = curSelPanel
                                            )
                                        }
                                    }
                                    lastRepairSnapshot?.recycle()
                                    lastRepairSnapshot = LastRepairSnapshot(roi, beforeCrop)
                                    bitmapRevision++
                                    undoVersion++
                                    showToast("${opts.engineMode.labelId} selesai ($repairedPx px).")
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

    /** Menjalankan `Auto Ink Lokal` (`extractAutoInkAdaptive`) pada kotak seleksi `targetBox`. */
    fun runAdaptiveAutoInkOnBox(targetBox: HarvestBox?) {
        if (activeJob?.isActive == true) return
        val bmp = baseBitmap
        val box = targetBox ?: pendingRepairBox
        if (box == null) {
            showToast("Seret kotak di sekitar teks panel terlebih dahulu.")
            return
        }
        val roiRes = RepairMaskHelper.computeHarvestRoi(box, bmp.width, bmp.height, margin = 6)
        val roi = (roiRes as? HarvestRoiResult.Valid)?.roi ?: run {
            showToast("Area terlalu kecil atau melampaui batas 1,9 MP.")
            return
        }
        val protectFrame = repairSettings.protectFrame
        activeJob = scope.launch {
            busyMessage = "Mendeteksi tinta lokal adaptif..."
            try {
                val roiCrop = withContext(Dispatchers.Default) { CanvasPaintOps.copyRoiBitmap(bmp, roi) }
                val roiBuf = withContext(Dispatchers.Default) { RgbaBuffer.fromBitmap(roiCrop) }
                roiCrop.recycle()
                val roiDirect = withContext(Dispatchers.Default) { roiBuf.toDirectByteBuffer() }
                val outMaskDirect = java.nio.ByteBuffer.allocateDirect(roi.w * roi.h * 4)

                val res = engine.extractAutoInkAdaptive(
                    roiDirect = roiDirect,
                    roiW = roi.w,
                    roiH = roi.h,
                    windowRadius = 12,
                    contrastThreshold = 28f,
                    protectFrame = protectFrame,
                    outMaskDirect = outMaskDirect
                )
                when (res) {
                    is EngineResult.Failure -> if (res.code != NativeStatus.ERR_CANCELLED) showToast(res.message)
                    is EngineResult.Success -> {
                        val info = res.data
                        if (info.selectedPixels <= 0) {
                            showToast("Teks kontras lokal tidak terdeteksi di kotak tersebut.")
                        } else {
                            outMaskDirect.rewind()
                            val bytes = ByteArray(outMaskDirect.remaining())
                            outMaskDirect.get(bytes)
                            withContext(Dispatchers.Default) {
                                CanvasPaintOps.applyRoiMaskRgba(maskBitmap, roi, bytes, replaceExistingInRoi = true)
                            }
                            pendingRepairBox = HarvestBox(
                                roi.x.toDouble(),
                                roi.y.toDouble(),
                                (roi.x + roi.w).toDouble(),
                                (roi.y + roi.h).toDouble()
                            )
                            maskRevision++
                            showToast("Auto Ink Lokal: ${info.selectedPixels} px ditandai. Atur -1/+1 atau tekan Terapkan.")
                        }
                    }
                }
            } finally {
                busyMessage = null
                activeJob = null
            }
        }
    }

    /** Menjalankan detektor `Teks Outline` (`extractOutlinedTextMask`) untuk teks terang ber-outline gelap. */
    fun runOutlinedTextMaskOnBox(targetBox: HarvestBox?) {
        if (activeJob?.isActive == true) return
        val bmp = baseBitmap
        val box = targetBox ?: pendingRepairBox
        if (box == null) {
            showToast("Seret kotak di sekitar teks ber-outline terlebih dahulu.")
            return
        }
        val roiRes = RepairMaskHelper.computeHarvestRoi(box, bmp.width, bmp.height, margin = 6)
        val roi = (roiRes as? HarvestRoiResult.Valid)?.roi ?: run {
            showToast("Area terlalu kecil atau melampaui batas 1,9 MP.")
            return
        }
        val protectFrame = repairSettings.protectFrame
        activeJob = scope.launch {
            busyMessage = "Mendeteksi Teks Outline..."
            try {
                val roiCrop = withContext(Dispatchers.Default) { CanvasPaintOps.copyRoiBitmap(bmp, roi) }
                val roiBuf = withContext(Dispatchers.Default) { RgbaBuffer.fromBitmap(roiCrop) }
                roiCrop.recycle()
                val roiDirect = withContext(Dispatchers.Default) { roiBuf.toDirectByteBuffer() }
                val outMaskDirect = java.nio.ByteBuffer.allocateDirect(roi.w * roi.h * 4)

                val res = engine.extractOutlinedTextMask(
                    roiDirect = roiDirect,
                    roiW = roi.w,
                    roiH = roi.h,
                    brightThresh = 185,
                    darkThresh = 85,
                    expandPx = 1,
                    protectFrame = protectFrame,
                    outMaskDirect = outMaskDirect
                )
                when (res) {
                    is EngineResult.Failure -> if (res.code != NativeStatus.ERR_CANCELLED) showToast(res.message)
                    is EngineResult.Success -> {
                        val info = res.data
                        if (info.selectedPixels <= 0) {
                            showToast("Teks terang ber-outline gelap tidak terdeteksi di kotak tersebut.")
                        } else {
                            outMaskDirect.rewind()
                            val bytes = ByteArray(outMaskDirect.remaining())
                            outMaskDirect.get(bytes)
                            withContext(Dispatchers.Default) {
                                CanvasPaintOps.applyRoiMaskRgba(maskBitmap, roi, bytes, replaceExistingInRoi = true)
                            }
                            pendingRepairBox = HarvestBox(
                                roi.x.toDouble(),
                                roi.y.toDouble(),
                                (roi.x + roi.w).toDouble(),
                                (roi.y + roi.h).toDouble()
                            )
                            maskRevision++
                            showToast("Teks Outline: ${info.selectedPixels} px ditandai. Atur -1/+1 atau tekan Terapkan.")
                        }
                    }
                }
            } finally {
                busyMessage = null
                activeJob = null
            }
        }
    }

    /** Menjalankan `Kunci Warna` (`extractColorKeyMask` OKLab) pada kotak aktif atau halaman. */
    fun runColorKeyMask() {
        if (activeJob?.isActive == true) return
        val bmp = baseBitmap
        val box = pendingRepairBox ?: run {
            if (bmp.width.toLong() * bmp.height.toLong() <= RepairMaskHelper.DEFAULT_MAX_HARVEST_PIXELS) {
                HarvestBox(0.0, 0.0, bmp.width.toDouble(), bmp.height.toDouble())
            } else {
                showToast("Gambar besar: seret kotak di sekitar teks skill dulu lalu tekan Tandai.")
                return
            }
        }
        val roiRes = RepairMaskHelper.computeHarvestRoi(box, bmp.width, bmp.height, margin = 8)
        val roi = (roiRes as? HarvestRoiResult.Valid)?.roi ?: run {
            showToast("Area melebihi 1,9 MP. Seret kotak lebih rapat di sekitar teks skill.")
            return
        }
        val opts = repairSettings
        val seedR = (opts.colorKeyArgb ushr 16) and 0xFF
        val seedG = (opts.colorKeyArgb ushr 8) and 0xFF
        val seedB = opts.colorKeyArgb and 0xFF

        activeJob = scope.launch {
            busyMessage = "Menyeleksi huruf berdasarkan Kunci Warna..."
            try {
                val roiCrop = withContext(Dispatchers.Default) { CanvasPaintOps.copyRoiBitmap(bmp, roi) }
                val roiBuf = withContext(Dispatchers.Default) { RgbaBuffer.fromBitmap(roiCrop) }
                roiCrop.recycle()
                val roiDirect = withContext(Dispatchers.Default) { roiBuf.toDirectByteBuffer() }
                val outMaskDirect = java.nio.ByteBuffer.allocateDirect(roi.w * roi.h * 4)

                val res = engine.extractColorKeyMask(
                    roiDirect = roiDirect,
                    roiW = roi.w,
                    roiH = roi.h,
                    seedR = seedR,
                    seedG = seedG,
                    seedB = seedB,
                    tolerance = opts.colorKeyTolerance,
                    edgeFeather = opts.colorKeyFeather,
                    expandAa = true,
                    protectFrame = opts.protectFrame,
                    outMaskDirect = outMaskDirect
                )
                when (res) {
                    is EngineResult.Failure -> if (res.code != NativeStatus.ERR_CANCELLED) showToast(res.message)
                    is EngineResult.Success -> {
                        val info = res.data
                        if (info.selectedPixels <= 0) {
                            showToast("Tidak ada piksel yang cocok dengan warna sampel. Naikkan toleransi atau ambil ulang dengan Pipet.")
                        } else {
                            outMaskDirect.rewind()
                            val bytes = ByteArray(outMaskDirect.remaining())
                            outMaskDirect.get(bytes)
                            withContext(Dispatchers.Default) {
                                CanvasPaintOps.applyRoiMaskRgba(maskBitmap, roi, bytes, replaceExistingInRoi = true)
                            }
                            pendingRepairBox = HarvestBox(
                                roi.x.toDouble(),
                                roi.y.toDouble(),
                                (roi.x + roi.w).toDouble(),
                                (roi.y + roi.h).toDouble()
                            )
                            maskRevision++
                            showToast("Kunci Warna: ${info.selectedPixels} px ditandai. Tekan Terapkan.")
                        }
                    }
                }
            } finally {
                busyMessage = null
                activeJob = null
            }
        }
    }

    /** Morfologi masker cepat (`-1`, `+1`, `+2` px) tanpa me-reset mode aktif (`sticky`). */
    fun runMorphPendingMask(radiusStep: Int) {
        if (activeJob?.isActive == true) return
        val box = pendingRepairBox ?: return
        val bmp = baseBitmap
        val pad = max(4, abs(radiusStep) + 4)
        val x0 = floor(box.minX - pad).toInt().coerceIn(0, bmp.width - 1)
        val y0 = floor(box.minY - pad).toInt().coerceIn(0, bmp.height - 1)
        val x1 = ceil(box.maxX + pad).toInt().coerceIn(x0 + 1, bmp.width)
        val y1 = ceil(box.maxY + pad).toInt().coerceIn(y0 + 1, bmp.height)
        val roi = RoiRectDto(x0, y0, x1 - x0, y1 - y0)
        if (roi.w.toLong() * roi.h.toLong() > RepairMaskHelper.DEFAULT_MAX_HARVEST_PIXELS) {
            showToast("Area masker terlalu besar untuk morfologi.")
            return
        }

        activeJob = scope.launch {
            try {
                val maskCrop = withContext(Dispatchers.Default) { CanvasPaintOps.copyRoiBitmap(maskBitmap, roi) }
                val maskBuf = withContext(Dispatchers.Default) { RgbaBuffer.fromBitmap(maskCrop) }
                maskCrop.recycle()
                val maskDirect = withContext(Dispatchers.Default) { maskBuf.toDirectByteBuffer() }

                when (val res = engine.morphMaskRgba(maskDirect, roi.w, roi.h, radiusStep)) {
                    is EngineResult.Failure -> showToast(res.message)
                    is EngineResult.Success -> {
                        withContext(Dispatchers.Default) {
                            maskBuf.copyFromDirectByteBuffer(maskDirect)
                            CanvasPaintOps.applyRoiMaskRgba(maskBitmap, roi, maskBuf.bytes, replaceExistingInRoi = true)
                        }
                        if (res.data.activePixels <= 0) {
                            clearRepairMask()
                            showToast("Masker kosong setelah dikecilkan.")
                        } else {
                            if (radiusStep > 0) {
                                pendingRepairBox = HarvestBox(
                                    x0.toDouble(),
                                    y0.toDouble(),
                                    x1.toDouble(),
                                    y1.toDouble()
                                )
                            }
                            maskRevision++
                        }
                    }
                }
            } finally {
                activeJob = null
            }
        }
    }

    fun handleAutoInkTap(ix: Double, iy: Double) {
        if (activeJob?.isActive == true) return
        if (repairSettings.adaptiveAutoInk) {
            val bmp = baseBitmap
            val halfW = (bmp.width * 0.18).coerceIn(70.0, 220.0)
            val halfH = (bmp.height * 0.08).coerceIn(50.0, 150.0)
            val localBox = HarvestBox(
                (ix - halfW).coerceIn(0.0, bmp.width.toDouble()),
                (iy - halfH).coerceIn(0.0, bmp.height.toDouble()),
                (ix + halfW).coerceIn(0.0, bmp.width.toDouble()),
                (iy + halfH).coerceIn(0.0, bmp.height.toDouble())
            )
            runAdaptiveAutoInkOnBox(localBox)
            return
        }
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
        val curPanels = panels
        val curSelPanel = selectedPanelId
        val strokeAnchor = if (opts.mode == BrushMode.CLONE) {
            val resolved = CloneStampMath.resolveAnchorDst(opts.cloneAligned, cloneAlignedAnchor, points.first())
            if (opts.cloneAligned && cloneAlignedAnchor == null) {
                cloneAlignedAnchor = resolved
            }
            resolved
        } else {
            null
        }

        scope.launch {
            val capturedBefore = withContext(Dispatchers.IO) { activeUndoManager.captureBeforeRaster(bmp, dirtyRoi) }
            withContext(Dispatchers.Default) {
                if (opts.mode == BrushMode.PAINT) {
                    CanvasPaintOps.paintSolidStroke(bmp, points, opts)
                } else {
                    val src = cloneSource ?: return@withContext
                    val snap = bmp.copy(Bitmap.Config.ARGB_8888, false)
                    try {
                        CanvasPaintOps.paintCloneStroke(bmp, snap, points, src.first, src.second, opts, anchorDst = strokeAnchor)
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
                        afterSelectedId = selectedLayerId,
                        beforePanels = curPanels,
                        beforeSelectedPanelId = curSelPanel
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
                    syncPageNow()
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
                syncPageNow()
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
                syncPageNow()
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
                            multiQueue = rec.multiQueue,
                            panels = rec.panels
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

    // Impor model AI LaMa (.onnx) lokal via SAF
    val lamaModelImportLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.OpenDocument()
    ) { uri: Uri? ->
        if (uri == null) return@rememberLauncherForActivityResult
        val fileName = runCatching {
            context.contentResolver.query(uri, arrayOf(OpenableColumns.DISPLAY_NAME), null, null, null)?.use { c ->
                if (c.moveToFirst()) c.getString(0) else null
            }
        }.getOrNull()
        activeJob?.cancel()
        activeJob = scope.launch {
            busyMessage = "Memvalidasi & mengimpor model .onnx..."
            lamaDialogError = null
            try {
                val res = LamaModelManager.importLocalModel(context, uri, fileName)
                res.onSuccess {
                    lamaModelInfo = LamaModelManager.getModelInfo(context)
                    showLamaModelDialog = false
                    showToast("Model AI LaMa lokal siap digunakan (${LamaModelManager.formatSizeMb(lamaModelInfo.fileSizeBytes)}).")
                }.onFailure { err ->
                    val msg = err.message ?: "Gagal mengimpor model .onnx."
                    lamaDialogError = msg
                    showToast(msg)
                }
            } finally {
                busyMessage = null
                activeJob = null
            }
        }
    }

    fun startLamaModelDownload() {
        if (isDownloadingLama) return
        isDownloadingLama = true
        lamaDownloadPercent = 0
        lamaDownloadedBytes = 0L
        lamaTotalBytes = LamaModelManager.DEFAULT_MODEL_SIZE_BYTES
        lamaDialogError = null
        lamaModelInfo = LamaModelManager.getModelInfo(context, isDownloading = true)
        lamaDownloadJob = scope.launch {
            try {
                val res = LamaModelManager.downloadModel(
                    context = context,
                    onProgress = { pct, dl, total ->
                        lamaDownloadPercent = pct
                        lamaDownloadedBytes = dl
                        lamaTotalBytes = total
                    }
                )
                res.onSuccess {
                    lamaModelInfo = LamaModelManager.getModelInfo(context)
                    showLamaModelDialog = false
                    showToast("Model AI LaMa siap digunakan secara offline (${LamaModelManager.formatSizeMb(lamaModelInfo.fileSizeBytes)}).")
                }.onFailure { err ->
                    if (err is kotlinx.coroutines.CancellationException) {
                        showToast("Unduhan model AI LaMa dibatalkan.")
                    } else {
                        val msg = err.message ?: "Gagal mengunduh model AI LaMa."
                        lamaDialogError = msg
                        showToast(msg)
                    }
                }
            } finally {
                isDownloadingLama = false
                lamaDownloadJob = null
                lamaModelInfo = LamaModelManager.getModelInfo(context)
            }
        }
    }

    fun cancelLamaModelDownload() {
        lamaDownloadJob?.cancel()
        lamaDownloadJob = null
        isDownloadingLama = false
        lamaModelInfo = LamaModelManager.getModelInfo(context)
    }

    fun deleteLamaModel() {
        LamaModelManager.deleteModel(context)
        lamaModelInfo = LamaModelManager.getModelInfo(context)
        if (repairSettings.engineMode == RepairEngineMode.AI_LAMA) {
            repairSettings = repairSettings.copy(engineMode = RepairEngineMode.SMART_PLUS)
        }
        showToast("Model AI LaMa dihapus dari penyimpanan HP.")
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
                val (bmp, shouldRecycle) = ExportManager.compositePage(baseBitmap, layers, req.first, textRenderer, panels)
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
                syncPageNow()
                if (!allPages || pageManager.pageCount <= 1) {
                    busyMessage = "Mengekspor ${mode.labelId}..."
                    val fileName = ExportAndDecodeSafety.buildExportFileName(projectTitle, pageIndex, pageCount, mode)
                    val (bmp, shouldRecycle) = ExportManager.compositePage(baseBitmap, layers, mode, textRenderer, panels)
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
                        val (comp, shouldRecycle) = ExportManager.compositePage(pageBmp, rec.layers, mode, textRenderer, rec.panels)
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
                val (bmp, shouldRecycle) = ExportManager.compositePage(baseBitmap, layers, mode, textRenderer, panels)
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

    // --- Fase 3A: Alat Bersih ---

    fun handleCleanTap(ix: Double, iy: Double) {
        if (activeJob?.isActive == true) return
        val curPanels = panels
        val curSelPanel = selectedPanelId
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
                                        afterSelectedId = nextSel,
                                        beforePanels = curPanels,
                                        beforeSelectedPanelId = curSelPanel
                                    )
                                }
                            } else if (nextLayers != beforeLayers) {
                                activeUndoManager.recordLayerChange(
                                    beforeLayers = beforeLayers,
                                    beforeSelectedId = beforeSel,
                                    afterLayers = nextLayers,
                                    afterSelectedId = nextSel,
                                    beforePanels = curPanels,
                                    beforeSelectedPanelId = curSelPanel
                                )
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
        val curPanels = panels
        val curSelPanel = selectedPanelId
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

                var dirtyRoi: RoiRectDto? = null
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
                            afterSelectedId = nextSel,
                            beforePanels = curPanels,
                            beforeSelectedPanelId = curSelPanel
                        )
                    }
                } else if (builtLayers.isNotEmpty() || nextLayers != beforeLayers) {
                    activeUndoManager.recordLayerChange(
                        beforeLayers = beforeLayers,
                        beforeSelectedId = beforeSel,
                        afterLayers = nextLayers,
                        afterSelectedId = nextSel,
                        beforePanels = curPanels,
                        beforeSelectedPanelId = curSelPanel
                    )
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
        activeUndoManager.recordLayerChange(
            beforeLayers = before,
            beforeSelectedId = beforeSel,
            afterLayers = next,
            afterSelectedId = newLayer.id,
            beforePanels = panels,
            beforeSelectedPanelId = selectedPanelId,
            afterPanels = panels,
            afterSelectedPanelId = null
        )
        layers = next
        selectedLayerId = newLayer.id
        selectedPanelId = null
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
            showPanelPropertiesSheet ||
            showRepairOptionsSheet ||
            showBrushOptionsSheet ||
            showMultiQueueSheet ||
            showScriptSheet ||
            showStylesSheet ||
            showPagesSheet ||
            activeTool == EditorTool.EYEDROPPER ||
            pendingRepairBox != null ||
            selectedLayerId != null ||
            selectedPanelId != null ||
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
            showPanelPropertiesSheet -> showPanelPropertiesSheet = false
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
            selectedPanelId != null -> selectedPanelId = null
            activeTool != EditorTool.SELECT -> activeTool = EditorTool.SELECT
        }
    }

    val selectedLayer = layers.firstOrNull { it.id == selectedLayerId }
    val selectedPanel = panels.firstOrNull { it.id == selectedPanelId }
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
                                                syncPageNow()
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
                                                syncPageNow()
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
                                    panels = res.panels
                                    selectedPanelId = res.selectedPanelId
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
                                    panels = res.panels
                                    selectedPanelId = res.selectedPanelId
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
                            Row(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .background(InkoraShade)
                                    .horizontalScroll(rememberScrollState())
                                    .padding(horizontal = 10.dp, vertical = 6.dp),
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
                        }
                        EditorTool.REPAIR -> {
                            RepairQuickBar(
                                settings = repairSettings,
                                hasPendingMask = pendingRepairBox != null,
                                hasLastRepair = lastRepairSnapshot != null,
                                autoInkPickMode = autoInkPickMode,
                                onSettingsChange = { next ->
                                    val switchedToLama =
                                        next.engineMode == RepairEngineMode.AI_LAMA &&
                                            repairSettings.engineMode != RepairEngineMode.AI_LAMA
                                    repairSettings = next
                                    if (switchedToLama &&
                                        LamaModelManager.evaluateModelStatus(
                                            LamaModelManager.getModelFile(context),
                                            isDownloadingLama
                                        ) != LamaModelStatus.READY
                                    ) {
                                        lamaDialogFromRepair = true
                                        lamaDialogError = null
                                        showLamaModelDialog = true
                                    }
                                },
                                onToggleAutoInkPick = {
                                    autoInkPickMode = !autoInkPickMode
                                    if (autoInkPickMode) showToast("Ketuk balon/panel untuk menandai tinta otomatis.")
                                },
                                onRunAdaptiveAutoInk = { runAdaptiveAutoInkOnBox(pendingRepairBox) },
                                onRunOutlinedTextMask = { runOutlinedTextMaskOnBox(pendingRepairBox) },
                                onOpenColorKeyColorPicker = { colorPickerTarget = ColorTarget.COLOR_KEY },
                                onPickColorKeyEyedropper = { startEyedropper(ColorTarget.COLOR_KEY, fromProperties = false) },
                                onRunColorKeyMask = ::runColorKeyMask,
                                onMorphMask = ::runMorphPendingMask,
                                onAddRebuildPanel = ::createSystemPanelFromContext,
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
                                onSettingsChange = { next ->
                                    if (next.cloneAligned != brushSettings.cloneAligned) {
                                        cloneAlignedAnchor = null
                                    }
                                    brushSettings = next
                                    if (next.mode == BrushMode.PAINT) pickingCloneSource = false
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
                        EditorTool.SELECT, EditorTool.TEXT -> {
                            Row(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .background(InkoraShade)
                                    .horizontalScroll(rememberScrollState())
                                    .padding(horizontal = 10.dp, vertical = 5.dp),
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.spacedBy(8.dp)
                            ) {
                                AssistChip(
                                    onClick = ::createSystemPanelFromContext,
                                    leadingIcon = { Icon(Icons.Default.Layers, contentDescription = null, modifier = Modifier.size(16.dp)) },
                                    label = { Text("+ Panel Sistem") }
                                )
                                if (selectedPanel != null) {
                                    AssistChip(
                                        onClick = { showPanelPropertiesSheet = true },
                                        leadingIcon = { Icon(Icons.Default.Tune, contentDescription = null, modifier = Modifier.size(16.dp)) },
                                        label = { Text("Edit Panel") }
                                    )
                                }
                                if (selectedLayer != null) {
                                    AssistChip(
                                        onClick = { showPropertiesSheet = true },
                                        leadingIcon = { Icon(Icons.Default.Tune, contentDescription = null, modifier = Modifier.size(16.dp)) },
                                        label = { Text("Properti Teks") }
                                    )
                                }
                            }
                        }
                    }
                }
            }
            }
        },
        bottomBar = {
            if (!isFullscreenPreview) {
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
                            selected = showPropertiesSheet || showPanelPropertiesSheet,
                            onClick = {
                                when {
                                    selectedLayer != null -> showPropertiesSheet = true
                                    selectedPanel != null -> showPanelPropertiesSheet = true
                                    else -> showToast("Pilih layer teks atau panel sistem terlebih dahulu.")
                                }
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
                panels = panels,
                renderedPanels = renderedPanels,
                selectedPanelId = selectedPanelId,
                activeTool = activeTool,
                repairSettings = repairSettings,
                autoInkPickMode = autoInkPickMode,
                brushSettings = brushSettings,
                cloneSource = cloneSource,
                cloneAlignedAnchor = cloneAlignedAnchor,
                pickingCloneSource = pickingCloneSource,
                multiRegions = multiQueue,
                multiSettings = multiSettings,
                previewMode = isFullscreenPreview,
                panOverrideMode = panOverrideMode,
                onTogglePanOverride = { panOverrideMode = !panOverrideMode },
                textRenderer = textRenderer,
                onSelectLayer = { id ->
                    selectedLayerId = id
                    if (id != null) {
                        selectedPanelId = null
                        activeTool = EditorTool.SELECT
                    }
                },
                onOpenLayerProperties = { id ->
                    selectedLayerId = id
                    selectedPanelId = null
                    activeTool = EditorTool.SELECT
                    showPropertiesSheet = true
                },
                onSelectPanel = { id ->
                    selectedPanelId = id
                    if (id != null) {
                        selectedLayerId = null
                        activeTool = EditorTool.SELECT
                    }
                },
                onOpenPanelProperties = { id ->
                    selectedPanelId = id
                    selectedLayerId = null
                    activeTool = EditorTool.SELECT
                    showPanelPropertiesSheet = true
                },
                onUpdatePanelLive = { updated, coalesceKey -> applyPanelEdit(updated, coalesceKey) },
                onCleanTap = ::handleCleanTap,
                onAddTextTap = { ix, iy ->
                    val before = layers
                    val beforeSel = selectedLayerId
                    val newLayer = TextLayer(text = "Teks baru", x = ix, y = iy)
                    val next = before + newLayer
                    activeUndoManager.recordLayerChange(
                        beforeLayers = before,
                        beforeSelectedId = beforeSel,
                        afterLayers = next,
                        afterSelectedId = newLayer.id,
                        beforePanels = panels,
                        beforeSelectedPanelId = selectedPanelId,
                        afterPanels = panels,
                        afterSelectedPanelId = null
                    )
                    layers = next
                    selectedLayerId = newLayer.id
                    selectedPanelId = null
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
                    val rectBox = HarvestBox(
                        min(x0, x1).toDouble().coerceIn(0.0, baseBitmap.width.toDouble()),
                        min(y0, y1).toDouble().coerceIn(0.0, baseBitmap.height.toDouble()),
                        max(x0, x1).toDouble().coerceIn(0.0, baseBitmap.width.toDouble()),
                        max(y0, y1).toDouble().coerceIn(0.0, baseBitmap.height.toDouble())
                    )
                    if (repairSettings.adaptiveAutoInk) {
                        if (!repairSettings.combineStrokes) clearRepairMask()
                        runAdaptiveAutoInkOnBox(rectBox)
                    } else if (repairSettings.outlinedTextMode) {
                        if (!repairSettings.combineStrokes) clearRepairMask()
                        runOutlinedTextMaskOnBox(rectBox)
                    } else if (repairSettings.colorKeyMode) {
                        if (!repairSettings.combineStrokes) clearRepairMask()
                        pendingRepairBox = pendingRepairBox?.merge(rectBox) ?: rectBox
                        runColorKeyMask()
                    } else {
                        CanvasPaintOps.drawMaskRect(maskBitmap, x0, y0, x1, y1)
                        maskRevision++
                        val merged = pendingRepairBox?.merge(rectBox) ?: rectBox
                        pendingRepairBox = merged
                        if (!repairSettings.combineStrokes) runHarvestRepair(merged)
                    }
                },
                onRepairDirectionFinished = { dirLine ->
                    repairSettings = repairSettings.copy(directionLine = dirLine, directionPickMode = false)
                    showToast("Arah Smart+ diatur (${dirLine.angleDeg.roundToInt()}°).")
                },
                onAutoInkTap = ::handleAutoInkTap,
                onPickCloneSource = { sx, sy ->
                    cloneSource = sx to sy
                    cloneAlignedAnchor = null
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
                    } else if (reopenPanelPropertiesAfterEyedropper && selectedPanelId != null) {
                        showPanelPropertiesSheet = true
                    }
                    reopenPropertiesAfterEyedropper = false
                    reopenPanelPropertiesAfterEyedropper = false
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
            lamaModelInfo = lamaModelInfo,
            isDownloadingLama = isDownloadingLama,
            lamaDownloadPercent = lamaDownloadPercent,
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
            onDownloadLamaModel = {
                showProjectSheet = false
                lamaDialogFromRepair = false
                lamaDialogError = null
                showLamaModelDialog = true
                startLamaModelDownload()
            },
            onCancelLamaDownload = ::cancelLamaModelDownload,
            onImportLamaModel = {
                lamaModelImportLauncher.launch(arrayOf("application/octet-stream", "*/*"))
            },
            onDeleteLamaModel = ::deleteLamaModel,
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

    if (showLamaModelDialog) {
        LamaModelDialog(
            isDownloading = isDownloadingLama,
            downloadPercent = lamaDownloadPercent,
            downloadedBytes = lamaDownloadedBytes,
            totalBytes = lamaTotalBytes,
            errorMessage = lamaDialogError,
            showUseSmartPlusAction = lamaDialogFromRepair,
            onDownloadNow = ::startLamaModelDownload,
            onCancelDownload = ::cancelLamaModelDownload,
            onImportLocalOnnx = {
                lamaModelImportLauncher.launch(arrayOf("application/octet-stream", "*/*"))
            },
            onUseSmartPlus = {
                showLamaModelDialog = false
                repairSettings = repairSettings.copy(engineMode = RepairEngineMode.SMART_PLUS)
                showToast("Beralih ke mode Smart+ (tanpa model AI).")
            },
            onDismiss = { showLamaModelDialog = false }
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
            scriptRemaining = scriptQueue.remainingEntries.map { it.text },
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
            onReloadAinzPresets = {
                scope.launch {
                    val res = withContext(Dispatchers.IO) {
                        runCatching {
                            context.assets.open("presets/ainz-styles.json").bufferedReader().use { it.readText() }
                        }.mapCatching { raw ->
                            styleStore.mergePresetPack(raw).getOrThrow()
                        }
                    }
                    res.onSuccess { added ->
                        styleStoreRevision++
                        showToast(
                            if (added > 0) "Preset Ainz: $added gaya baru ditambahkan."
                            else "Semua 14 preset Ainz sudah tersedia."
                        )
                    }.onFailure { err ->
                        showToast("Gagal memuat preset Ainz: ${err.message ?: "berkas rusak"}")
                    }
                }
            },
            onImportStylesJson = { stylesImportPicker.launch(arrayOf("application/json", "text/plain", "*/*")) },
            onExportStylesJson = { stylesExportLauncher.launch("Inkora-Gaya.json") },
            onDismiss = { showStylesSheet = false }
        )
    }

    if (showPagesSheet) {
        val summaries = remember(pagesVersion, layers.size, panels.size, multiQueue.size) {
            syncPageNow()
            pageManager.summaries()
        }
        PagesSheet(
            pages = summaries,
            onSelectPage = { targetIdx ->
                scope.launch {
                    val rec = withContext(Dispatchers.IO) {
                        syncPageNow()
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
                        syncPageNow()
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
                        syncPageNow()
                        pageManager.duplicateCurrentPage()
                    }
                    bindActivePage(rec)
                    showToast("Halaman diduplikasi.")
                }
            },
            onDeletePage = { delIdx ->
                scope.launch {
                    val rec = withContext(Dispatchers.IO) {
                        syncPageNow()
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

    // --- Sheet Properti Panel Sistem, Tipografi & Pemilih Warna ---

    if (showPanelPropertiesSheet && selectedPanel != null) {
        PanelPropertiesSheet(
            panel = selectedPanel,
            maxPageW = (baseBitmap.width * 1.2).roundToInt(),
            maxPageH = (baseBitmap.height * 1.2).roundToInt(),
            onUpdate = { nextPanel, key -> applyPanelEdit(nextPanel, key) },
            onSampleFromBackdrop = {
                val (topC, botC) = PanelRenderer.sampleBackdropGradient(
                    baseBitmap,
                    selectedPanel.x,
                    selectedPanel.y,
                    selectedPanel.w,
                    selectedPanel.h
                )
                applyPanelEdit(selectedPanel.copy(colorTopArgb = topC, colorBottomArgb = botC))
                showToast("Warna gradasi disampel dari latar.")
            },
            onPickTopColor = { colorPickerTarget = ColorTarget.PANEL_TOP },
            onPickBottomColor = { colorPickerTarget = ColorTarget.PANEL_BOTTOM },
            onPickBorderColor = { colorPickerTarget = ColorTarget.PANEL_BORDER },
            onPickGlowColor = { colorPickerTarget = ColorTarget.PANEL_GLOW },
            onDelete = {
                val beforeP = panels
                val nextP = beforeP.filterNot { it.id == selectedPanel.id }
                activeUndoManager.recordLayerChange(
                    beforeLayers = layers,
                    beforeSelectedId = selectedLayerId,
                    afterLayers = layers,
                    afterSelectedId = selectedLayerId,
                    beforePanels = beforeP,
                    beforeSelectedPanelId = selectedPanel.id,
                    afterPanels = nextP,
                    afterSelectedPanelId = null
                )
                panels = nextP
                selectedPanelId = null
                showPanelPropertiesSheet = false
                undoVersion++
            },
            onDismiss = { showPanelPropertiesSheet = false }
        )
    }

    if (showPropertiesSheet && selectedLayer != null) {
        ModalBottomSheet(onDismissRequest = { showPropertiesSheet = false }) {
            TextPropertiesSheetContent(
                layer = selectedLayer,
                fonts = availableFonts,
                fontManager = fontManager,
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
                    activeUndoManager.recordLayerChange(
                        beforeLayers = before,
                        beforeSelectedId = selectedLayer.id,
                        afterLayers = next,
                        afterSelectedId = null,
                        beforePanels = panels,
                        beforeSelectedPanelId = selectedPanelId
                    )
                    layers = next
                    selectedLayerId = null
                    showPropertiesSheet = false
                    undoVersion++
                }
            )
        }
    }

    val activeColorTarget = colorPickerTarget
    if (activeColorTarget != null) {
        val isPanelColor = activeColorTarget == ColorTarget.PANEL_TOP ||
            activeColorTarget == ColorTarget.PANEL_BOTTOM ||
            activeColorTarget == ColorTarget.PANEL_BORDER ||
            activeColorTarget == ColorTarget.PANEL_GLOW
        val currentArgb: Int? = when (activeColorTarget) {
            ColorTarget.FILL -> selectedLayer?.colorArgb
            ColorTarget.FILL_GRADIENT_MID -> selectedLayer?.gradientMidArgb
            ColorTarget.FILL_GRADIENT -> selectedLayer?.gradientToArgb
            ColorTarget.STROKE -> selectedLayer?.strokeColorArgb
            ColorTarget.STROKE_GRADIENT -> selectedLayer?.strokeGradientToArgb
            ColorTarget.STROKE2 -> selectedLayer?.stroke2ColorArgb
            ColorTarget.GLOW -> selectedLayer?.glowColorArgb
            ColorTarget.EXTRUDE -> selectedLayer?.extrudeColorArgb
            ColorTarget.SHADOW -> selectedLayer?.shadowColorArgb
            ColorTarget.BRUSH -> brushSettings.colorArgb
            ColorTarget.COLOR_KEY -> repairSettings.colorKeyArgb
            ColorTarget.PANEL_TOP -> selectedPanel?.colorTopArgb
            ColorTarget.PANEL_BOTTOM -> selectedPanel?.colorBottomArgb
            ColorTarget.PANEL_BORDER -> selectedPanel?.borderColorArgb
            ColorTarget.PANEL_GLOW -> selectedPanel?.glowColorArgb
        }
        if (currentArgb != null) {
            ColorPickerSheet(
                title = activeColorTarget.title,
                initialArgb = currentArgb,
                onDismiss = { colorPickerTarget = null },
                onColorSelected = { argb -> applyColorToTarget(activeColorTarget, argb) },
                onPickEyedropper = {
                    val isTextColor = !isPanelColor &&
                        activeColorTarget != ColorTarget.BRUSH &&
                        activeColorTarget != ColorTarget.COLOR_KEY
                    startEyedropper(
                        target = activeColorTarget,
                        fromProperties = isTextColor,
                        fromPanelProperties = isPanelColor
                    )
                }
            )
        }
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
    fontManager: InkoraFontManager,
    onUpdate: (TextLayer, coalesceKey: String?, autoRefit: Boolean) -> Unit,
    onReflow: (TextLayer) -> Unit,
    onOpenColorPicker: (ColorTarget) -> Unit,
    onImportFont: () -> Unit,
    onDelete: () -> Unit
) {
    val selectedFontLabel = InkoraFontManager.displayLabel(layer.fontFamily)
    var subTab by remember { mutableStateOf(TextPropSubTab.BASIC) }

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
            Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                InkoraSegmentedControl(
                    options = TextPropSubTab.entries.map { SegmentedOption(it, it.label) },
                    selected = subTab,
                    onSelect = { subTab = it }
                )
                IconButton(onClick = onDelete) {
                    Icon(Icons.Default.Delete, contentDescription = "Hapus layer", tint = InkoraDanger)
                }
            }
        }

        // Kotak isi dialog selalu tampil di bagian atas agar cepat diedit kapan saja
        OutlinedTextField(
            value = layer.text,
            onValueChange = { txt -> onUpdate(layer.copy(text = txt, rows = null), "text_${layer.id}", true) },
            label = { Text("Isi dialog / skill") },
            minLines = 2,
            maxLines = 4,
            modifier = Modifier.fillMaxWidth()
        )

        when (subTab) {
            TextPropSubTab.BASIC -> {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.SpaceBetween
                ) {
                    Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                        Text("Font:", style = MaterialTheme.typography.labelLarge)
                        Surface(color = Color(0xFFE0E8FF), shape = RoundedCornerShape(8.dp)) {
                            Text(
                                text = selectedFontLabel,
                                style = MaterialTheme.typography.labelMedium,
                                fontWeight = FontWeight.Bold,
                                color = InkoraBlue,
                                modifier = Modifier.padding(horizontal = 8.dp, vertical = 3.dp)
                            )
                        }
                    }
                    TextButton(onClick = onImportFont) { Text("+ Impor TTF/OTF") }
                }
                Row(
                    modifier = Modifier.horizontalScroll(rememberScrollState()),
                    horizontalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    fonts.forEach { family ->
                        val active = layer.fontFamily.equals(family, ignoreCase = true) ||
                            (InkoraFontManager.resolveAinzFont(layer.fontFamily)?.spec?.fileName == family)
                        val displayName = InkoraFontManager.displayLabel(family)
                        val realSublabel = InkoraFontManager.realNameSublabel(family)
                        val previewFontFamily = remember(family) {
                            runCatching {
                                androidx.compose.ui.text.font.FontFamily(
                                    fontManager.resolveTypeface(family, bold = false, italic = false)
                                )
                            }.getOrNull()
                        }
                        Surface(
                            shape = RoundedCornerShape(12.dp),
                            color = if (active) Color(0xFFE0E8FF) else Color.White,
                            border = BorderStroke(
                                width = if (active) 1.5.dp else 1.dp,
                                color = if (active) InkoraBlue else Color(0xFFCBD5E1)
                            ),
                            modifier = Modifier
                                .clip(RoundedCornerShape(12.dp))
                                .clickable { onReflow(layer.copy(fontFamily = family)) }
                        ) {
                            Column(
                                modifier = Modifier.padding(horizontal = 12.dp, vertical = 7.dp),
                                verticalArrangement = Arrangement.spacedBy(1.dp)
                            ) {
                                Text(
                                    text = displayName,
                                    fontFamily = previewFontFamily,
                                    style = MaterialTheme.typography.labelLarge,
                                    fontWeight = FontWeight.Bold,
                                    color = if (active) InkoraBlue else InkoraInk,
                                    maxLines = 1
                                )
                                if (realSublabel != null) {
                                    Text(
                                        text = realSublabel,
                                        style = MaterialTheme.typography.labelSmall,
                                        color = InkoraMuted,
                                        maxLines = 1
                                    )
                                }
                            }
                        }
                    }
                }

                Text("Ukuran: ${layer.size} px", style = MaterialTheme.typography.bodySmall)
                Slider(
                    value = layer.size.toFloat(),
                    onValueChange = { onUpdate(layer.copy(size = it.roundToInt(), rows = null), "size_${layer.id}", false) },
                    valueRange = 8f..140f
                )

                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .horizontalScroll(rememberScrollState()),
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
                    FilterChip(
                        selected = layer.allCaps,
                        onClick = { onUpdate(layer.copy(allCaps = !layer.allCaps, rows = null), null, true) },
                        label = { Text("AA", fontWeight = FontWeight.Bold) }
                    )
                    Spacer(Modifier.width(4.dp))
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
                    onValueChange = { onUpdate(layer.copy(opacity = TextEffectLimits.clampOpacity(it.roundToInt())), "opac_${layer.id}", false) },
                    valueRange = 5f..100f
                )

                Text("Mode Blend Layer", style = MaterialTheme.typography.labelLarge)
                FlowRow(horizontalArrangement = Arrangement.spacedBy(6.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                    LayerBlendMode.entries.forEach { bm ->
                        FilterChip(
                            selected = layer.blendMode == bm,
                            onClick = { onUpdate(layer.copy(blendMode = bm), null, false) },
                            label = { Text(bm.labelId) }
                        )
                    }
                }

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
            }

            TextPropSubTab.EFFECTS -> {
                Text("Warna & Gradasi Isi (2–3 Warna)", style = MaterialTheme.typography.labelLarge)
                FlowRow(
                    horizontalArrangement = Arrangement.spacedBy(10.dp),
                    verticalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    ColorChipButton(if (layer.gradient) "Awal" else "Teks", layer.colorArgb) {
                        onOpenColorPicker(ColorTarget.FILL)
                    }
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Text("Gradasi", style = MaterialTheme.typography.bodySmall)
                        Spacer(Modifier.width(6.dp))
                        Switch(checked = layer.gradient, onCheckedChange = { onUpdate(layer.copy(gradient = it), null, false) })
                    }
                    if (layer.gradient) {
                        InkoraToggleChip(
                            label = "3 Warna",
                            checked = layer.gradientMidEnabled,
                            onClick = { onUpdate(layer.copy(gradientMidEnabled = !layer.gradientMidEnabled), null, false) }
                        )
                        if (layer.gradientMidEnabled) {
                            ColorChipButton("Tengah", layer.gradientMidArgb) {
                                onOpenColorPicker(ColorTarget.FILL_GRADIENT_MID)
                            }
                        }
                        ColorChipButton("Akhir", layer.gradientToArgb) {
                            onOpenColorPicker(ColorTarget.FILL_GRADIENT)
                        }
                    }
                }
                if (layer.gradient) {
                    Text("Sudut gradasi: ${layer.gradientAngle.roundToInt()}°", style = MaterialTheme.typography.bodySmall)
                    Slider(
                        value = layer.gradientAngle,
                        onValueChange = { onUpdate(layer.copy(gradientAngle = it), "gangle_${layer.id}", false) },
                        valueRange = 0f..360f
                    )
                }

                HorizontalDivider(color = InkoraBorder)

                Text("Stroke Dalam (Stroke 1)", style = MaterialTheme.typography.labelLarge)
                FlowRow(horizontalArrangement = Arrangement.spacedBy(10.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Text("Aktif", style = MaterialTheme.typography.bodySmall)
                        Spacer(Modifier.width(6.dp))
                        Switch(checked = layer.stroke, onCheckedChange = { onUpdate(layer.copy(stroke = it), null, false) })
                    }
                    if (layer.stroke) {
                        ColorChipButton("Tepi 1", layer.strokeColorArgb) { onOpenColorPicker(ColorTarget.STROKE) }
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
                    Text("Tebal Stroke 1: ${layer.strokeSize} px", style = MaterialTheme.typography.bodySmall)
                    Slider(
                        value = layer.strokeSize.toFloat(),
                        onValueChange = { onUpdate(layer.copy(strokeSize = it.roundToInt()), "stroke_${layer.id}", false) },
                        valueRange = 1f..24f
                    )
                }

                HorizontalDivider(color = InkoraBorder)

                Text("Dual Stroke Terluar (Stroke 2)", style = MaterialTheme.typography.labelLarge)
                Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Text("Aktif", style = MaterialTheme.typography.bodySmall)
                        Spacer(Modifier.width(6.dp))
                        Switch(checked = layer.stroke2, onCheckedChange = { onUpdate(layer.copy(stroke2 = it), null, false) })
                    }
                    if (layer.stroke2) {
                        ColorChipButton("Tepi Luar", layer.stroke2ColorArgb) { onOpenColorPicker(ColorTarget.STROKE2) }
                    }
                }
                if (layer.stroke2) {
                    Text("Tebal Stroke 2: ${layer.stroke2Size} px", style = MaterialTheme.typography.bodySmall)
                    Slider(
                        value = layer.stroke2Size.toFloat(),
                        onValueChange = {
                            onUpdate(layer.copy(stroke2Size = TextEffectLimits.clampStroke2Size(it.roundToInt())), "stroke2_${layer.id}", false)
                        },
                        valueRange = 1f..28f
                    )
                }

                HorizontalDivider(color = InkoraBorder)

                Text("Outer Glow (Pendar Neon)", style = MaterialTheme.typography.labelLarge)
                Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Text("Aktif", style = MaterialTheme.typography.bodySmall)
                        Spacer(Modifier.width(6.dp))
                        Switch(checked = layer.glow, onCheckedChange = { onUpdate(layer.copy(glow = it), null, false) })
                    }
                    if (layer.glow) {
                        ColorChipButton("Warna Glow", layer.glowColorArgb) { onOpenColorPicker(ColorTarget.GLOW) }
                    }
                }
                if (layer.glow) {
                    Text(
                        "Radius glow: ${layer.glowRadius.roundToInt()} px  •  Opasitas: ${layer.glowOpacity}%",
                        style = MaterialTheme.typography.bodySmall
                    )
                    Slider(
                        value = layer.glowRadius,
                        onValueChange = { onUpdate(layer.copy(glowRadius = TextEffectLimits.clampGlowRadius(it)), "glowr_${layer.id}", false) },
                        valueRange = 1f..56f
                    )
                    Slider(
                        value = layer.glowOpacity.toFloat(),
                        onValueChange = { onUpdate(layer.copy(glowOpacity = TextEffectLimits.clampOpacity(it.roundToInt())), "glowo_${layer.id}", false) },
                        valueRange = 5f..100f
                    )
                }

                HorizontalDivider(color = InkoraBorder)

                Text("3D Extrude / Long Shadow", style = MaterialTheme.typography.labelLarge)
                Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                    Text("Langkah 3D: ${layer.extrudeSteps}", style = MaterialTheme.typography.bodySmall, modifier = Modifier.weight(1f))
                    if (layer.extrudeSteps > 0) {
                        ColorChipButton("Warna 3D", layer.extrudeColorArgb) { onOpenColorPicker(ColorTarget.EXTRUDE) }
                    }
                }
                Slider(
                    value = layer.extrudeSteps.toFloat(),
                    onValueChange = {
                        onUpdate(layer.copy(extrudeSteps = TextEffectLimits.clampExtrudeSteps(it.roundToInt())), "exts_${layer.id}", false)
                    },
                    valueRange = 0f..32f
                )
                if (layer.extrudeSteps > 0) {
                    Text(
                        "Arah 3D: X=${String.format("%.1f", layer.extrudeOffsetX)} px  •  Y=${String.format("%.1f", layer.extrudeOffsetY)} px",
                        style = MaterialTheme.typography.bodySmall
                    )
                    Slider(
                        value = layer.extrudeOffsetX,
                        onValueChange = { onUpdate(layer.copy(extrudeOffsetX = TextEffectLimits.clampExtrudeOffset(it)), "extx_${layer.id}", false) },
                        valueRange = -8f..8f
                    )
                    Slider(
                        value = layer.extrudeOffsetY,
                        onValueChange = { onUpdate(layer.copy(extrudeOffsetY = TextEffectLimits.clampExtrudeOffset(it)), "exty_${layer.id}", false) },
                        valueRange = -8f..8f
                    )
                }

                HorizontalDivider(color = InkoraBorder)

                Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Text("Bayangan Jatuh", style = MaterialTheme.typography.bodySmall)
                        Spacer(Modifier.width(6.dp))
                        Switch(checked = layer.shadow, onCheckedChange = { onUpdate(layer.copy(shadow = it), null, false) })
                    }
                    if (layer.shadow) {
                        ColorChipButton("Warna", layer.shadowColorArgb) { onOpenColorPicker(ColorTarget.SHADOW) }
                    }
                }
            }

            TextPropSubTab.SHAPE -> {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.SpaceBetween
                ) {
                    Text("Skala & Kemiringan Huruf", style = MaterialTheme.typography.labelLarge)
                    TextButton(
                        onClick = {
                            onUpdate(layer.copy(horizontalScale = 1f, verticalScale = 1f, skewX = 0f), null, false)
                        }
                    ) {
                        Text("Reset Skala")
                    }
                }
                Text("Skala Horizontal: ${(layer.horizontalScale * 100).roundToInt()}%", style = MaterialTheme.typography.bodySmall)
                Slider(
                    value = layer.horizontalScale,
                    onValueChange = { onUpdate(layer.copy(horizontalScale = TextEffectLimits.clampScale(it)), "hscale_${layer.id}", false) },
                    valueRange = 0.50f..2.00f
                )
                Text("Skala Vertikal: ${(layer.verticalScale * 100).roundToInt()}%", style = MaterialTheme.typography.bodySmall)
                Slider(
                    value = layer.verticalScale,
                    onValueChange = { onUpdate(layer.copy(verticalScale = TextEffectLimits.clampScale(it)), "vscale_${layer.id}", false) },
                    valueRange = 0.50f..2.00f
                )
                Text("Kemiringan (Skew X): ${String.format("%.2f", layer.skewX)}", style = MaterialTheme.typography.bodySmall)
                Slider(
                    value = layer.skewX,
                    onValueChange = { onUpdate(layer.copy(skewX = TextEffectLimits.clampSkewX(it)), "skew_${layer.id}", false) },
                    valueRange = -0.60f..0.60f
                )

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
