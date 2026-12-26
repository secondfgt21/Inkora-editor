package id.impura.inkora.ui.editor

import android.graphics.Bitmap
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.foundation.gestures.calculateCentroid
import androidx.compose.foundation.gestures.calculatePan
import androidx.compose.foundation.gestures.calculateZoom
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.PanTool
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.PathEffect
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.StrokeJoin
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.drawscope.withTransform
import androidx.compose.ui.graphics.nativeCanvas
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalViewConfiguration
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.IntSize
import androidx.compose.ui.unit.dp
import id.impura.inkora.editor.BrushMode
import id.impura.inkora.editor.BrushSettings
import id.impura.inkora.editor.CanvasPaintOps
import id.impura.inkora.editor.CloneStampMath
import id.impura.inkora.editor.EditorTool
import id.impura.inkora.editor.LastRepairSnapshot
import id.impura.inkora.editor.LoupeSample
import id.impura.inkora.editor.LoupeSampler
import id.impura.inkora.editor.MultiPickMode
import id.impura.inkora.editor.MultiSettings
import id.impura.inkora.editor.PanelLayer
import id.impura.inkora.editor.QueuedRegion
import id.impura.inkora.editor.RepairDirectionLine
import id.impura.inkora.editor.RepairEngineMode
import id.impura.inkora.editor.RepairMaskHelper
import id.impura.inkora.editor.RepairSelectionShape
import id.impura.inkora.editor.RepairSettings
import id.impura.inkora.editor.TextLayer
import id.impura.inkora.ui.theme.InkoraBlue
import id.impura.inkora.ui.theme.InkoraInk
import id.impura.inkora.ui.theme.InkoraStage
import kotlin.math.abs
import kotlin.math.atan2
import kotlin.math.cos
import kotlin.math.floor
import kotlin.math.hypot
import kotlin.math.max
import kotlin.math.min
import kotlin.math.roundToInt
import kotlin.math.sin

private const val SAFE_GPU_TILE_SIZE = 2048
private const val HANDLE_HIT_RADIUS_PX = 44f

/**
 * Helper matematika murni untuk clamp pan kanvas dan konversi posisi thumb scrollbar vertikal ↔ `panY`.
 */
object CanvasViewportMath {
    const val EDGE_MARGIN_PX: Float = 32f

    fun clampPan(
        panX: Float,
        panY: Float,
        viewportW: Float,
        viewportH: Float,
        imgW: Int,
        imgH: Int,
        zoom: Float
    ): Pair<Float, Float> {
        if (viewportW <= 0f || viewportH <= 0f || imgW <= 0 || imgH <= 0 || zoom <= 0f) {
            return panX to panY
        }
        val scaledW = imgW * zoom
        val scaledH = imgH * zoom
        val clampedX = if (scaledW <= viewportW) {
            panX.coerceIn(0f, (viewportW - scaledW).coerceAtLeast(0f))
        } else {
            panX.coerceIn(viewportW - scaledW - EDGE_MARGIN_PX, EDGE_MARGIN_PX)
        }
        val clampedY = if (scaledH <= viewportH) {
            panY.coerceIn(0f, (viewportH - scaledH).coerceAtLeast(0f))
        } else {
            panY.coerceIn(viewportH - scaledH - EDGE_MARGIN_PX, EDGE_MARGIN_PX)
        }
        return clampedX to clampedY
    }

    fun verticalScrollFraction(panY: Float, viewportH: Float, scaledH: Float): Float {
        if (scaledH <= viewportH || viewportH <= 0f) return 0f
        val minPanY = viewportH - scaledH - EDGE_MARGIN_PX
        val maxPanY = EDGE_MARGIN_PX
        val range = (maxPanY - minPanY).coerceAtLeast(1f)
        return ((maxPanY - panY) / range).coerceIn(0f, 1f)
    }

    fun panYFromScrollFraction(fraction: Float, viewportH: Float, scaledH: Float): Float {
        if (scaledH <= viewportH || viewportH <= 0f) {
            return ((viewportH - scaledH) / 2f).coerceAtLeast(0f)
        }
        val minPanY = viewportH - scaledH - EDGE_MARGIN_PX
        val maxPanY = EDGE_MARGIN_PX
        return maxPanY - fraction.coerceIn(0f, 1f) * (maxPanY - minPanY)
    }

    fun thumbFraction(viewportH: Float, scaledH: Float): Float {
        if (scaledH <= 0f || viewportH <= 0f) return 1f
        return (viewportH / scaledH).coerceIn(0.08f, 1f)
    }
}

private data class DisplayTile(
    val x: Int,
    val y: Int,
    val w: Int,
    val h: Int,
    val image: ImageBitmap
)

private fun sliceBitmapForGpu(bitmap: Bitmap): List<DisplayTile> {
    if (bitmap.width <= SAFE_GPU_TILE_SIZE * 2 && bitmap.height <= SAFE_GPU_TILE_SIZE * 2) {
        return listOf(DisplayTile(0, 0, bitmap.width, bitmap.height, bitmap.asImageBitmap()))
    }
    val tiles = ArrayList<DisplayTile>()
    var y = 0
    while (y < bitmap.height) {
        val th = min(SAFE_GPU_TILE_SIZE, bitmap.height - y)
        var x = 0
        while (x < bitmap.width) {
            val tw = min(SAFE_GPU_TILE_SIZE, bitmap.width - x)
            val sub = Bitmap.createBitmap(bitmap, x, y, tw, th)
            tiles.add(DisplayTile(x, y, tw, th, sub.asImageBitmap()))
            x += tw
        }
        y += th
    }
    return tiles
}

/** Validasi konveksitas quad 4 sudut (`Warp.valid` di `effects.js`). */
fun isQuadConvexValid(q: DoubleArray): Boolean {
    if (q.size != 8) return false
    for (v in q) {
        if (!v.isFinite() || abs(v) > 3.0) return false
    }
    for (i in 0 until 4) {
        val x = q[i * 2]
        val y = q[i * 2 + 1]
        val a = q[((i + 1) % 4) * 2]
        val b = q[((i + 1) % 4) * 2 + 1]
        val c = q[((i + 2) % 4) * 2]
        val d = q[((i + 2) % 4) * 2 + 1]
        if ((a - x) * (d - y) - (b - y) * (c - x) <= 0.04) return false
    }
    return true
}

private enum class DragMode {
    NONE,
    MOVE_LAYER,
    RESIZE_WIDTH,
    ROTATE_LAYER,
    QUAD_CORNER,
    MOVE_PANEL,
    RESIZE_PANEL
}

private data class LiveCloneGhost(
    val centerX: Float,
    val centerY: Float,
    val sizePx: Int,
    val image: ImageBitmap
)

/**
 * Kanvas 4 lapisan (`base`, `panels`, `mask`, `ink`) di atas panggung `#EBEDF3` bertitik.
 *
 * Mendukung:
 * - Pinch-to-zoom & pan 2 jari dengan pembatalan instan goresan/aksi 1 jari begitu jari ke-2 menyentuh.
 * - `Bersih` (ketuk balon), `Pulihkan` V2 (kuas/kotak seleksi + garis arah `Smart+` + Auto Ink + *hold-to-peek*),
 *   `Kuas` (Cat solid & Kloning V2 dengan Ghost Preview + crosshair sumber), `Pipet` (Loupe 11×11),
 *   `Rebuild Panel Sistem` (`PanelLayer` di bawah teks), `Teks`, & `Pilih`.
 */
@Composable
fun EditorCanvas(
    pageId: String,
    baseBitmap: Bitmap,
    bitmapRevision: Int,
    maskOverlay: Bitmap?,
    maskRevision: Int = 0,
    peekSnapshot: LastRepairSnapshot? = null,
    isPeekingOriginal: Boolean = false,
    layers: List<TextLayer>,
    renderedLayers: Map<String, RenderedTextBitmap>,
    selectedLayerId: String?,
    panels: List<PanelLayer> = emptyList(),
    renderedPanels: Map<String, RenderedPanelBitmap> = emptyMap(),
    selectedPanelId: String? = null,
    activeTool: EditorTool,
    repairSettings: RepairSettings = RepairSettings(),
    autoInkPickMode: Boolean = false,
    brushSettings: BrushSettings = BrushSettings(),
    cloneSource: Pair<Float, Float>? = null,
    cloneAlignedAnchor: Pair<Float, Float>? = null,
    pickingCloneSource: Boolean = false,
    multiRegions: List<QueuedRegion> = emptyList(),
    multiSettings: MultiSettings = MultiSettings(),
    previewMode: Boolean = false,
    panOverrideMode: Boolean = false,
    onTogglePanOverride: () -> Unit = {},
    resetZoomSignal: Int = 0,
    textRenderer: TextRenderer,
    onSelectLayer: (String?) -> Unit,
    onOpenLayerProperties: (String) -> Unit = {},
    onSelectPanel: (String?) -> Unit = {},
    onOpenPanelProperties: (String) -> Unit = {},
    onUpdatePanelLive: (PanelLayer, coalesceKey: String) -> Unit = { _, _ -> },
    onCleanTap: (Double, Double) -> Unit,
    onAddTextTap: (Double, Double) -> Unit,
    onRepairStrokeFinished: (List<Pair<Float, Float>>) -> Unit = {},
    onRepairRectFinished: (Float, Float, Float, Float) -> Unit = { _, _, _, _ -> },
    onRepairDirectionFinished: (RepairDirectionLine) -> Unit = {},
    onAutoInkTap: (Double, Double) -> Unit = { _, _ -> },
    onPickCloneSource: (Float, Float) -> Unit = { _, _ -> },
    onBrushStrokeFinished: (List<Pair<Float, Float>>) -> Unit = {},
    onMultiTap: (Double, Double) -> Unit = { _, _ -> },
    onMultiBoxFinished: (Float, Float, Float, Float) -> Unit = { _, _, _, _ -> },
    onEyedropperCommit: (Int, String) -> Unit = { _, _ -> },
    onUpdateLayerLive: (TextLayer, coalesceKey: String) -> Unit,
    onRequestReflow: (String) -> Unit,
    modifier: Modifier = Modifier
) {
    val displayTiles = remember(baseBitmap, bitmapRevision) { sliceBitmapForGpu(baseBitmap) }
    val maskTiles = remember(maskOverlay, maskRevision) {
        maskOverlay?.let { sliceBitmapForGpu(it) }.orEmpty()
    }
    val peekImage = remember(peekSnapshot, isPeekingOriginal) {
        if (isPeekingOriginal && peekSnapshot != null && !peekSnapshot.beforeBitmap.isRecycled) {
            peekSnapshot.beforeBitmap.asImageBitmap()
        } else {
            null
        }
    }

    val imgW = baseBitmap.width
    val imgH = baseBitmap.height

    var viewportW by remember { mutableFloatStateOf(0f) }
    var viewportH by remember { mutableFloatStateOf(0f) }
    var zoom by remember { mutableFloatStateOf(1f) }
    var panX by remember { mutableFloatStateOf(0f) }
    var panY by remember { mutableFloatStateOf(0f) }

    // Kunci fit-to-screen: hanya dijalankan saat pageId berubah, dimensi gambar berubah, atau reset manual
    var lastFittedPageId by remember { mutableStateOf<String?>(null) }
    var lastFittedW by remember { mutableIntStateOf(0) }
    var lastFittedH by remember { mutableIntStateOf(0) }
    var lastResetSignal by remember { mutableIntStateOf(resetZoomSignal) }

    // Pratinjau sapuan / kotak / garis arah / clone ghost / crosshair / pipet loupe in-flight
    var liveStrokePoints by remember { mutableStateOf<List<Pair<Float, Float>>>(emptyList()) }
    var liveRect by remember { mutableStateOf<Pair<Offset, Offset>?>(null) }
    var liveDirectionLine by remember { mutableStateOf<RepairDirectionLine?>(null) }
    var liveCloneSourcePos by remember { mutableStateOf<Pair<Float, Float>?>(null) }
    var liveCloneGhost by remember { mutableStateOf<LiveCloneGhost?>(null) }
    var activeLoupeSample by remember { mutableStateOf<LoupeSample?>(null) }
    var activeLoupeScreenPos by remember { mutableStateOf(Offset.Zero) }

    val hasViewport = viewportW > 0f && viewportH > 0f
    LaunchedEffect(pageId, imgW, imgH, resetZoomSignal, hasViewport) {
        if (!hasViewport || imgW <= 0 || imgH <= 0) return@LaunchedEffect
        val shouldFit = lastFittedPageId != pageId ||
            lastFittedW != imgW ||
            lastFittedH != imgH ||
            lastResetSignal != resetZoomSignal
        if (shouldFit) {
            val fit = min(
                (viewportW - 32f) / imgW.toFloat(),
                (viewportH - 32f) / imgH.toFloat()
            ).coerceIn(0.15f, 4f)
            zoom = fit
            panX = (viewportW - imgW * fit) / 2f
            panY = (viewportH - imgH * fit) / 2f
            lastFittedPageId = pageId
            lastFittedW = imgW
            lastFittedH = imgH
            lastResetSignal = resetZoomSignal
        }
    }

    val isDragTool = !previewMode && (
        (activeTool == EditorTool.REPAIR && !autoInkPickMode) ||
            (activeTool == EditorTool.BRUSH && !pickingCloneSource) ||
            (activeTool == EditorTool.MULTI && multiSettings.pickMode != MultiPickMode.TAP)
        )

    val touchSlop = LocalViewConfiguration.current.touchSlop
    val latestBitmap by rememberUpdatedState(baseBitmap)
    val latestLayers by rememberUpdatedState(layers)
    val latestRendered by rememberUpdatedState(renderedLayers)
    val latestSelectedId by rememberUpdatedState(selectedLayerId)
    val latestPanels by rememberUpdatedState(panels)
    val latestSelectedPanelId by rememberUpdatedState(selectedPanelId)
    val latestTool by rememberUpdatedState(activeTool)
    val latestRepairSettings by rememberUpdatedState(repairSettings)
    val latestAutoInkPick by rememberUpdatedState(autoInkPickMode)
    val latestBrushSettings by rememberUpdatedState(brushSettings)
    val latestCloneSource by rememberUpdatedState(cloneSource)
    val latestCloneAnchor by rememberUpdatedState(cloneAlignedAnchor)
    val latestPickingClone by rememberUpdatedState(pickingCloneSource)
    val latestMultiSettings by rememberUpdatedState(multiSettings)
    val latestPreviewMode by rememberUpdatedState(previewMode)
    val latestPanOverride by rememberUpdatedState(panOverrideMode)
    val latestIsDragTool by rememberUpdatedState(isDragTool)

    val latestOnSelect by rememberUpdatedState(onSelectLayer)
    val latestOnOpenProperties by rememberUpdatedState(onOpenLayerProperties)
    val latestOnSelectPanel by rememberUpdatedState(onSelectPanel)
    val latestOnOpenPanelProperties by rememberUpdatedState(onOpenPanelProperties)
    val latestOnUpdatePanel by rememberUpdatedState(onUpdatePanelLive)
    val latestOnClean by rememberUpdatedState(onCleanTap)
    val latestOnAddText by rememberUpdatedState(onAddTextTap)
    val latestOnRepairStroke by rememberUpdatedState(onRepairStrokeFinished)
    val latestOnRepairRect by rememberUpdatedState(onRepairRectFinished)
    val latestOnRepairDirection by rememberUpdatedState(onRepairDirectionFinished)
    val latestOnAutoInk by rememberUpdatedState(onAutoInkTap)
    val latestOnPickClone by rememberUpdatedState(onPickCloneSource)
    val latestOnBrushStroke by rememberUpdatedState(onBrushStrokeFinished)
    val latestOnMultiTap by rememberUpdatedState(onMultiTap)
    val latestOnMultiBox by rememberUpdatedState(onMultiBoxFinished)
    val latestOnEyedropper by rememberUpdatedState(onEyedropperCommit)
    val latestOnUpdate by rememberUpdatedState(onUpdateLayerLive)
    val latestOnReflow by rememberUpdatedState(onRequestReflow)

    fun screenToImage(pt: Offset): Offset = Offset((pt.x - panX) / zoom, (pt.y - panY) / zoom)
    fun imageToScreen(ix: Float, iy: Float): Offset = Offset(panX + ix * zoom, panY + iy * zoom)

    fun applyClampedPan(nextX: Float, nextY: Float) {
        val (cx, cy) = CanvasViewportMath.clampPan(nextX, nextY, viewportW, viewportH, imgW, imgH, zoom)
        panX = cx
        panY = cy
    }

    fun clearLivePreviews() {
        liveStrokePoints = emptyList()
        liveRect = null
        liveDirectionLine = null
        liveCloneSourcePos = null
        liveCloneGhost = null
        activeLoupeSample = null
    }

    fun updateLiveCloneGhost(cursorImg: Offset, anchorDst: Pair<Float, Float>) {
        val cs = latestCloneSource ?: return
        val bs = latestBrushSettings
        val ghostBmp = CanvasPaintOps.buildCloneGhostBitmap(
            sourceBitmap = latestBitmap,
            cursorX = cursorImg.x,
            cursorY = cursorImg.y,
            dstOriginX = anchorDst.first,
            dstOriginY = anchorDst.second,
            srcOriginX = cs.first,
            srcOriginY = cs.second,
            settings = bs
        ) ?: return
        liveCloneGhost = LiveCloneGhost(
            centerX = cursorImg.x,
            centerY = cursorImg.y,
            sizePx = ghostBmp.width,
            image = ghostBmp.asImageBitmap()
        )
    }

    Box(
        modifier = modifier
            .fillMaxSize()
            .background(InkoraStage)
            .onSizeChanged { size ->
                val newW = size.width.toFloat()
                val newH = size.height.toFloat()
                if (viewportW > 0f && viewportH > 0f &&
                    lastFittedPageId == pageId &&
                    lastFittedW == imgW &&
                    lastFittedH == imgH
                ) {
                    panX += (newW - viewportW) / 2f
                    panY += (newH - viewportH) / 2f
                }
                viewportW = newW
                viewportH = newH
            }
            .pointerInput(pageId, imgW, imgH) {
                awaitEachGesture {
                    val firstDown = awaitFirstDown(requireUnconsumed = false)
                    val startScreen = firstDown.position
                    val startImg = screenToImage(startScreen)

                    var multiTouchActive = false
                    var movedBeyondSlop = false
                    var dragMode = DragMode.NONE
                    var quadCornerIdx = -1
                    var dragStartLayer: TextLayer? = null
                    var dragStartPanel: PanelLayer? = null
                    var tappedAlreadySelectedId: String? = null
                    var tappedAlreadySelectedPanelId: String? = null
                    var dragStartQuad: DoubleArray? = null
                    var dragBoxW = 1.0
                    var dragBoxH = 1.0
                    var startAngleRad = 0.0

                    val isPreview = latestPreviewMode
                    val panOnlyNow = !isPreview && latestPanOverride && latestIsDragTool
                    val toolNow = if (isPreview) EditorTool.SELECT else latestTool
                    val inImageStart = startImg.x >= 0f && startImg.y >= 0f &&
                        startImg.x < imgW && startImg.y < imgH

                    val strokeBuf = ArrayList<Pair<Float, Float>>()

                    if (panOnlyNow) {
                        // Hanya geser/scroll kanvas dengan 1 jari
                    } else if (toolNow == EditorTool.EYEDROPPER && inImageStart) {
                        activeLoupeScreenPos = startScreen
                        activeLoupeSample = LoupeSampler.sampleBitmap11x11(
                            latestBitmap,
                            floor(startImg.x).toInt(),
                            floor(startImg.y).toInt()
                        )
                    } else if (toolNow == EditorTool.REPAIR && !latestAutoInkPick) {
                        val rs = latestRepairSettings
                        if (rs.engineMode == RepairEngineMode.SMART_PLUS && rs.directionPickMode) {
                            liveDirectionLine = RepairDirectionLine(startImg.x, startImg.y, startImg.x, startImg.y)
                        } else if (rs.shape == RepairSelectionShape.BRUSH) {
                            strokeBuf.add(startImg.x to startImg.y)
                            liveStrokePoints = strokeBuf.toList()
                        } else {
                            liveRect = startImg to startImg
                        }
                    } else if (toolNow == EditorTool.BRUSH && !latestPickingClone) {
                        val canDraw = latestBrushSettings.mode == BrushMode.PAINT || latestCloneSource != null
                        if (canDraw) {
                            strokeBuf.add(startImg.x to startImg.y)
                            liveStrokePoints = strokeBuf.toList()
                            if (latestBrushSettings.mode == BrushMode.CLONE) {
                                val cs = latestCloneSource
                                if (cs != null) {
                                    val anchor = CloneStampMath.resolveAnchorDst(
                                        latestBrushSettings.cloneAligned,
                                        latestCloneAnchor,
                                        startImg.x to startImg.y
                                    )
                                    liveCloneSourcePos = CloneStampMath.mapSourcePoint(
                                        targetX = startImg.x,
                                        targetY = startImg.y,
                                        dstOriginX = anchor.first,
                                        dstOriginY = anchor.second,
                                        srcOriginX = cs.first,
                                        srcOriginY = cs.second,
                                        imgW = imgW,
                                        imgH = imgH,
                                        clampToBounds = true,
                                        flipH = latestBrushSettings.cloneFlipH,
                                        flipV = latestBrushSettings.cloneFlipV,
                                        rotationDeg = latestBrushSettings.cloneRotationDeg
                                    )
                                    updateLiveCloneGhost(startImg, anchor)
                                }
                            }
                        }
                    } else if (toolNow == EditorTool.MULTI && latestMultiSettings.pickMode != MultiPickMode.TAP) {
                        liveRect = startImg to startImg
                    } else if (toolNow == EditorTool.SELECT && !isPreview) {
                        val sel = latestLayers.firstOrNull { it.id == latestSelectedId && it.visible }
                        if (sel != null) {
                            val rendered = latestRendered[sel.id]
                            val contentH = rendered?.contentHeight ?: (sel.size * 1.3)
                            val rad = Math.toRadians(sel.angle.toDouble())
                            val cosA = cos(rad).toFloat()
                            val sinA = sin(rad).toFloat()

                            fun localToScreen(lx: Float, ly: Float): Offset {
                                val rx = sel.x.toFloat() + lx * cosA - ly * sinA
                                val ry = sel.y.toFloat() + lx * sinA + ly * cosA
                                return imageToScreen(rx, ry)
                            }

                            if (sel.quad != null) {
                                val corners = textRenderer.warpCornersLocal(sel, contentH)
                                val (bw, bh) = textRenderer.warpBoxSize(sel, contentH)
                                for (i in corners.indices) {
                                    val cs = localToScreen(corners[i].first, corners[i].second)
                                    if (hypot(startScreen.x - cs.x, startScreen.y - cs.y) <= HANDLE_HIT_RADIUS_PX) {
                                        dragMode = DragMode.QUAD_CORNER
                                        quadCornerIdx = i
                                        dragStartLayer = sel
                                        dragStartQuad = sel.quad.copyOf()
                                        dragBoxW = bw
                                        dragBoxH = bh
                                        break
                                    }
                                }
                            } else {
                                val halfW = ((sel.w * sel.horizontalScale) / 2.0).toFloat()
                                val halfH = (contentH / 2.0).toFloat()
                                val resizeScreen = localToScreen(halfW + 8f, halfH + 8f)
                                val rotateScreen = localToScreen(0f, -halfH - 36f / zoom)
                                if (hypot(startScreen.x - resizeScreen.x, startScreen.y - resizeScreen.y) <= HANDLE_HIT_RADIUS_PX) {
                                    dragMode = DragMode.RESIZE_WIDTH
                                    dragStartLayer = sel
                                } else if (hypot(startScreen.x - rotateScreen.x, startScreen.y - rotateScreen.y) <= HANDLE_HIT_RADIUS_PX) {
                                    dragMode = DragMode.ROTATE_LAYER
                                    dragStartLayer = sel
                                    val centerScreen = imageToScreen(sel.x.toFloat(), sel.y.toFloat())
                                    startAngleRad = atan2(
                                        (startScreen.y - centerScreen.y).toDouble(),
                                        (startScreen.x - centerScreen.x).toDouble()
                                    )
                                }
                            }
                        }

                        // Cek handle resize PanelLayer terpilih bila tidak mengenai handle TextLayer
                        val selPanel = latestPanels.firstOrNull { it.id == latestSelectedPanelId && it.visible }
                        if (dragMode == DragMode.NONE && selPanel != null) {
                            val resizePanelScreen = imageToScreen(
                                (selPanel.x + selPanel.w * 0.5).toFloat() + 6f,
                                (selPanel.y + selPanel.h * 0.5).toFloat() + 6f
                            )
                            if (hypot(startScreen.x - resizePanelScreen.x, startScreen.y - resizePanelScreen.y) <= HANDLE_HIT_RADIUS_PX) {
                                dragMode = DragMode.RESIZE_PANEL
                                dragStartPanel = selPanel
                            }
                        }

                        if (dragMode == DragMode.NONE) {
                            val hit = latestLayers.asReversed().firstOrNull { l ->
                                if (!l.visible) return@firstOrNull false
                                val rendered = latestRendered[l.id]
                                val halfW = (l.w * l.horizontalScale * 0.55).coerceAtLeast(24.0)
                                val halfH = ((rendered?.contentHeight ?: (l.size * 1.4)) * 0.65).coerceAtLeast(24.0)
                                val dx = startImg.x - l.x
                                val dy = startImg.y - l.y
                                val rad = -Math.toRadians(l.angle.toDouble())
                                val lx = dx * cos(rad) - dy * sin(rad)
                                val ly = dx * sin(rad) + dy * cos(rad)
                                abs(lx) <= halfW && abs(ly) <= halfH
                            }
                            if (hit != null) {
                                dragMode = DragMode.MOVE_LAYER
                                dragStartLayer = hit
                                latestOnSelectPanel(null)
                                if (hit.id != latestSelectedId) {
                                    latestOnSelect(hit.id)
                                } else {
                                    tappedAlreadySelectedId = hit.id
                                }
                            } else {
                                val hitPanel = latestPanels.asReversed().firstOrNull { p ->
                                    p.visible && p.containsPoint(startImg.x.toDouble(), startImg.y.toDouble())
                                }
                                if (hitPanel != null) {
                                    dragMode = DragMode.MOVE_PANEL
                                    dragStartPanel = hitPanel
                                    latestOnSelect(null)
                                    if (hitPanel.id != latestSelectedPanelId) {
                                        latestOnSelectPanel(hitPanel.id)
                                    } else {
                                        tappedAlreadySelectedPanelId = hitPanel.id
                                    }
                                }
                            }
                        }
                    }

                    while (true) {
                        val event = awaitPointerEvent()
                        val pressed = event.changes.filter { it.pressed }
                        if (pressed.isEmpty()) break

                        if (pressed.size >= 2) {
                            // Begitu jari ke-2 menyentuh layar: batalkan aksi/goresan 1 jari secara bersih!
                            if (!multiTouchActive) {
                                multiTouchActive = true
                                dragMode = DragMode.NONE
                                strokeBuf.clear()
                                clearLivePreviews()
                            }
                            val zoomChange = event.calculateZoom()
                            val panChange = event.calculatePan()
                            val centroid = event.calculateCentroid(useCurrent = false)
                            if (zoomChange != 1f || panChange != Offset.Zero) {
                                val oldZoom = zoom
                                val newZoom = (oldZoom * zoomChange).coerceIn(0.15f, 8f)
                                val ratio = newZoom / oldZoom
                                val nextPanX = centroid.x - (centroid.x - panX) * ratio + panChange.x
                                val nextPanY = centroid.y - (centroid.y - panY) * ratio + panChange.y
                                zoom = newZoom
                                applyClampedPan(nextPanX, nextPanY)
                            }
                            event.changes.forEach { it.consume() }
                            continue
                        }

                        if (multiTouchActive) {
                            event.changes.forEach { it.consume() }
                            continue
                        }

                        val change = pressed.first()
                        val curScreen = change.position
                        val curImg = screenToImage(curScreen)
                        val totalDist = hypot(curScreen.x - startScreen.x, curScreen.y - startScreen.y)
                        if (!movedBeyondSlop && totalDist > touchSlop) {
                            movedBeyondSlop = true
                        }

                        if (panOnlyNow) {
                            if (movedBeyondSlop) {
                                val delta = change.position - change.previousPosition
                                applyClampedPan(panX + delta.x, panY + delta.y)
                                change.consume()
                            }
                            continue
                        }

                        when (toolNow) {
                            EditorTool.EYEDROPPER -> {
                                activeLoupeScreenPos = curScreen
                                if (curImg.x >= 0f && curImg.y >= 0f && curImg.x < imgW && curImg.y < imgH) {
                                    activeLoupeSample = LoupeSampler.sampleBitmap11x11(
                                        latestBitmap,
                                        floor(curImg.x).toInt(),
                                        floor(curImg.y).toInt()
                                    )
                                }
                                change.consume()
                            }
                            EditorTool.REPAIR -> {
                                if (!latestAutoInkPick) {
                                    val rs = latestRepairSettings
                                    if (rs.engineMode == RepairEngineMode.SMART_PLUS && rs.directionPickMode) {
                                        liveDirectionLine = RepairDirectionLine(startImg.x, startImg.y, curImg.x, curImg.y)
                                    } else if (rs.shape == RepairSelectionShape.BRUSH) {
                                        val last = strokeBuf.lastOrNull()
                                        if (last == null || hypot(curImg.x - last.first, curImg.y - last.second) >= 1.5f) {
                                            strokeBuf.add(curImg.x to curImg.y)
                                            liveStrokePoints = strokeBuf.toList()
                                        }
                                    } else {
                                        liveRect = startImg to curImg
                                    }
                                    change.consume()
                                } else if (movedBeyondSlop) {
                                    val delta = change.position - change.previousPosition
                                    applyClampedPan(panX + delta.x, panY + delta.y)
                                    change.consume()
                                }
                            }
                            EditorTool.BRUSH -> {
                                if (!latestPickingClone && strokeBuf.isNotEmpty()) {
                                    val last = strokeBuf.last()
                                    val distLast = hypot(curImg.x - last.first, curImg.y - last.second)
                                    if (distLast >= 1.5f) {
                                        strokeBuf.add(curImg.x to curImg.y)
                                        liveStrokePoints = strokeBuf.toList()
                                        if (latestBrushSettings.mode == BrushMode.CLONE) {
                                            val cs = latestCloneSource
                                            if (cs != null) {
                                                val anchor = CloneStampMath.resolveAnchorDst(
                                                    latestBrushSettings.cloneAligned,
                                                    latestCloneAnchor,
                                                    startImg.x to startImg.y
                                                )
                                                liveCloneSourcePos = CloneStampMath.mapSourcePoint(
                                                    targetX = curImg.x,
                                                    targetY = curImg.y,
                                                    dstOriginX = anchor.first,
                                                    dstOriginY = anchor.second,
                                                    srcOriginX = cs.first,
                                                    srcOriginY = cs.second,
                                                    imgW = imgW,
                                                    imgH = imgH,
                                                    clampToBounds = true,
                                                    flipH = latestBrushSettings.cloneFlipH,
                                                    flipV = latestBrushSettings.cloneFlipV,
                                                    rotationDeg = latestBrushSettings.cloneRotationDeg
                                                )
                                                val prevGhost = liveCloneGhost
                                                if (prevGhost == null || hypot(curImg.x - prevGhost.centerX, curImg.y - prevGhost.centerY) >= 2.5f) {
                                                    updateLiveCloneGhost(curImg, anchor)
                                                }
                                            }
                                        }
                                    }
                                    change.consume()
                                } else if (latestPickingClone && movedBeyondSlop) {
                                    val delta = change.position - change.previousPosition
                                    applyClampedPan(panX + delta.x, panY + delta.y)
                                    change.consume()
                                }
                            }
                            EditorTool.SELECT -> {
                                if (movedBeyondSlop) {
                                    val orig = dragStartLayer
                                    val origPanel = dragStartPanel
                                    if (orig != null && dragMode != DragMode.NONE) {
                                        val dxImg = (curScreen.x - startScreen.x) / zoom
                                        val dyImg = (curScreen.y - startScreen.y) / zoom
                                        when (dragMode) {
                                            DragMode.MOVE_LAYER -> {
                                                latestOnUpdate(
                                                    orig.copy(x = orig.x + dxImg, y = orig.y + dyImg),
                                                    "drag_${orig.id}"
                                                )
                                            }
                                            DragMode.RESIZE_WIDTH -> {
                                                val rad = -Math.toRadians(orig.angle.toDouble())
                                                val localDx = dxImg * cos(rad) - dyImg * sin(rad)
                                                val newW = (orig.w + localDx * 2.0).coerceIn(40.0, imgW.toDouble())
                                                latestOnUpdate(
                                                    orig.copy(w = newW, rows = null),
                                                    "resize_${orig.id}"
                                                )
                                            }
                                            DragMode.ROTATE_LAYER -> {
                                                val centerScreen = imageToScreen(orig.x.toFloat(), orig.y.toFloat())
                                                val curAngle = atan2(
                                                    (curScreen.y - centerScreen.y).toDouble(),
                                                    (curScreen.x - centerScreen.x).toDouble()
                                                )
                                                val deltaDeg = Math.toDegrees(curAngle - startAngleRad).toFloat()
                                                latestOnUpdate(
                                                    orig.copy(angle = ((orig.angle + deltaDeg) % 360f)),
                                                    "rotate_${orig.id}"
                                                )
                                            }
                                            DragMode.QUAD_CORNER -> {
                                                val qBase = dragStartQuad
                                                if (qBase != null && quadCornerIdx in 0..3) {
                                                    val rad = Math.toRadians(orig.angle.toDouble())
                                                    val lx = dxImg * cos(rad) + dyImg * sin(rad)
                                                    val ly = -dxImg * sin(rad) + dyImg * cos(rad)
                                                    val nextQ = qBase.copyOf()
                                                    nextQ[quadCornerIdx * 2] += lx / dragBoxW
                                                    nextQ[quadCornerIdx * 2 + 1] += ly / dragBoxH
                                                    if (isQuadConvexValid(nextQ)) {
                                                        latestOnUpdate(
                                                            orig.copy(quad = nextQ),
                                                            "quad_${orig.id}_$quadCornerIdx"
                                                        )
                                                    }
                                                }
                                            }
                                            else -> Unit
                                        }
                                        change.consume()
                                    } else if (origPanel != null && (dragMode == DragMode.MOVE_PANEL || dragMode == DragMode.RESIZE_PANEL)) {
                                        val dxImg = (curScreen.x - startScreen.x) / zoom
                                        val dyImg = (curScreen.y - startScreen.y) / zoom
                                        if (dragMode == DragMode.MOVE_PANEL) {
                                            latestOnUpdatePanel(
                                                origPanel.copy(x = origPanel.x + dxImg, y = origPanel.y + dyImg),
                                                "pdrag_${origPanel.id}"
                                            )
                                        } else {
                                            val newW = (origPanel.w + dxImg * 2.0).coerceIn(40.0, imgW.toDouble() * 1.2)
                                            val newH = (origPanel.h + dyImg * 2.0).coerceIn(32.0, imgH.toDouble() * 1.2)
                                            latestOnUpdatePanel(
                                                origPanel.copy(w = newW, h = newH),
                                                "presize_${origPanel.id}"
                                            )
                                        }
                                        change.consume()
                                    } else {
                                        val delta = change.position - change.previousPosition
                                        applyClampedPan(panX + delta.x, panY + delta.y)
                                        change.consume()
                                    }
                                }
                            }
                            EditorTool.MULTI -> {
                                if (latestMultiSettings.pickMode != MultiPickMode.TAP) {
                                    liveRect = startImg to curImg
                                    change.consume()
                                } else if (movedBeyondSlop) {
                                    val delta = change.position - change.previousPosition
                                    applyClampedPan(panX + delta.x, panY + delta.y)
                                    change.consume()
                                }
                            }
                            EditorTool.CLEAN, EditorTool.TEXT -> {
                                if (movedBeyondSlop) {
                                    val delta = change.position - change.previousPosition
                                    applyClampedPan(panX + delta.x, panY + delta.y)
                                    change.consume()
                                }
                            }
                        }
                    }

                    // Selesai gesture (jari terangkat)
                    val finishedLoupe = activeLoupeSample
                    val finishedRect = liveRect
                    val finishedDir = liveDirectionLine
                    clearLivePreviews()

                    if (!multiTouchActive && !panOnlyNow) {
                        val ix = startImg.x.toDouble()
                        val iy = startImg.y.toDouble()
                        when (toolNow) {
                            EditorTool.EYEDROPPER -> {
                                if (finishedLoupe != null) {
                                    latestOnEyedropper(finishedLoupe.centerArgb, finishedLoupe.hex)
                                }
                            }
                            EditorTool.REPAIR -> {
                                val rs = latestRepairSettings
                                if (latestAutoInkPick) {
                                    if (!movedBeyondSlop && inImageStart) {
                                        latestOnAutoInk(ix, iy)
                                    }
                                } else if (rs.engineMode == RepairEngineMode.SMART_PLUS && rs.directionPickMode) {
                                    if (finishedDir != null && hypot(finishedDir.x1 - finishedDir.x0, finishedDir.y1 - finishedDir.y0) >= 6f) {
                                        latestOnRepairDirection(finishedDir)
                                    }
                                } else if (rs.shape == RepairSelectionShape.BRUSH) {
                                    if (strokeBuf.isNotEmpty()) {
                                        latestOnRepairStroke(strokeBuf.toList())
                                    }
                                } else if (finishedRect != null) {
                                    val (a, b) = finishedRect
                                    if (abs(b.x - a.x) >= 3f && abs(b.y - a.y) >= 3f) {
                                        latestOnRepairRect(a.x, a.y, b.x, b.y)
                                    }
                                }
                            }
                            EditorTool.BRUSH -> {
                                if (latestPickingClone) {
                                    if (!movedBeyondSlop && inImageStart) {
                                        latestOnPickClone(startImg.x, startImg.y)
                                    }
                                } else if (strokeBuf.isNotEmpty()) {
                                    latestOnBrushStroke(strokeBuf.toList())
                                } else if (latestBrushSettings.mode == BrushMode.CLONE && latestCloneSource == null && !movedBeyondSlop && inImageStart) {
                                    latestOnPickClone(startImg.x, startImg.y)
                                }
                            }
                            EditorTool.MULTI -> {
                                if (latestMultiSettings.pickMode == MultiPickMode.TAP) {
                                    if (!movedBeyondSlop && inImageStart) {
                                        latestOnMultiTap(ix, iy)
                                    }
                                } else if (finishedRect != null) {
                                    val (a, b) = finishedRect
                                    latestOnMultiBox(a.x, a.y, b.x, b.y)
                                }
                            }
                            EditorTool.CLEAN -> if (!movedBeyondSlop && inImageStart) latestOnClean(ix, iy)
                            EditorTool.TEXT -> if (!movedBeyondSlop && inImageStart) latestOnAddText(ix, iy)
                            EditorTool.SELECT -> {
                                if (!movedBeyondSlop && tappedAlreadySelectedId != null && dragMode == DragMode.MOVE_LAYER) {
                                    latestOnOpenProperties(tappedAlreadySelectedId)
                                } else if (!movedBeyondSlop && tappedAlreadySelectedPanelId != null && dragMode == DragMode.MOVE_PANEL) {
                                    latestOnOpenPanelProperties(tappedAlreadySelectedPanelId)
                                } else if (!movedBeyondSlop && dragStartLayer == null && dragStartPanel == null) {
                                    latestOnSelect(null)
                                    latestOnSelectPanel(null)
                                } else if (dragMode == DragMode.RESIZE_WIDTH && dragStartLayer != null) {
                                    latestOnReflow(dragStartLayer.id)
                                }
                            }
                        }
                    }
                }
            }
    ) {
        Canvas(modifier = Modifier.fillMaxSize()) {
            // Latar panggung bertitik (#EBEDF3 + titik abu halus)
            val dotStep = 28f
            val dotColor = Color(0xFFD5DAE5)
            var dy = dotStep / 2f
            while (dy < size.height) {
                var dx = dotStep / 2f
                while (dx < size.width) {
                    drawCircle(dotColor, radius = 1.6f, center = Offset(dx, dy))
                    dx += dotStep
                }
                dy += dotStep
            }

            // Transformasi panggung gambar
            withTransform({
                translate(left = panX, top = panY)
                scale(scaleX = zoom, scaleY = zoom, pivot = Offset.Zero)
            }) {
                // Bayangan lembut halaman komik
                drawRect(
                    color = Color(0x221B2336),
                    topLeft = Offset(4f / zoom, 6f / zoom),
                    size = Size(baseBitmap.width.toFloat(), baseBitmap.height.toFloat())
                )

                // Lapisan 1: Base bitmap (dipecah ubin aman GPU bila gambar sangat tinggi)
                for (tile in displayTiles) {
                    drawImage(
                        image = tile.image,
                        dstOffset = IntOffset(tile.x, tile.y),
                        dstSize = IntSize(tile.w, tile.h)
                    )
                }

                // Hold-to-peek instan: gambar ulang potongan ROI sebelum-repair di atas base
                if (peekImage != null && peekSnapshot != null) {
                    drawImage(
                        image = peekImage,
                        dstOffset = IntOffset(peekSnapshot.roi.x, peekSnapshot.roi.y),
                        dstSize = IntSize(peekSnapshot.roi.w, peekSnapshot.roi.h)
                    )
                }

                // Lapisan 2: PanelLayer (Rebuild Panel Sistem) — selalu berada di bawah TextLayer!
                for (panel in panels) {
                    if (!panel.visible) continue
                    val renderedPanel = renderedPanels[panel.id] ?: continue
                    withTransform({
                        translate(left = panel.x.toFloat(), top = panel.y.toFloat())
                    }) {
                        drawImage(
                            image = renderedPanel.bitmap.asImageBitmap(),
                            dstOffset = IntOffset(renderedPanel.left.roundToInt(), renderedPanel.top.roundToInt()),
                            dstSize = IntSize(
                                renderedPanel.width.roundToInt().coerceAtLeast(1),
                                renderedPanel.height.roundToInt().coerceAtLeast(1)
                            )
                        )
                    }
                }

                // Lapisan 3: Mask seleksi Smart Repair (#FF345E semi-transparan)
                if (!isPeekingOriginal && !previewMode) {
                    for (tile in maskTiles) {
                        drawImage(
                            image = tile.image,
                            dstOffset = IntOffset(tile.x, tile.y),
                            dstSize = IntSize(tile.w, tile.h)
                        )
                    }
                }

                // Pratinjau sapuan in-flight (Pulihkan atau Kuas Cat)
                if (!previewMode && liveStrokePoints.isNotEmpty() &&
                    !(activeTool == EditorTool.BRUSH && brushSettings.mode == BrushMode.CLONE)
                ) {
                    val isRepair = activeTool == EditorTool.REPAIR
                    val strokeW = if (isRepair) {
                        repairSettings.brushSize.toFloat().coerceAtLeast(2f)
                    } else {
                        brushSettings.size.toFloat().coerceAtLeast(2f)
                    }
                    val previewColor = if (isRepair) {
                        Color(RepairMaskHelper.MASK_COLOR_ARGB)
                    } else {
                        val a = (brushSettings.opacity.coerceIn(10, 100) / 100f)
                        Color(brushSettings.colorArgb).copy(alpha = a)
                    }
                    if (liveStrokePoints.size == 1) {
                        drawCircle(
                            color = previewColor,
                            radius = strokeW / 2f,
                            center = Offset(liveStrokePoints[0].first, liveStrokePoints[0].second)
                        )
                    } else {
                        val path = Path().apply {
                            moveTo(liveStrokePoints[0].first, liveStrokePoints[0].second)
                            for (i in 1 until liveStrokePoints.size) {
                                lineTo(liveStrokePoints[i].first, liveStrokePoints[i].second)
                            }
                        }
                        drawPath(
                            path = path,
                            color = previewColor,
                            style = Stroke(width = strokeW, cap = StrokeCap.Round, join = StrokeJoin.Round)
                        )
                    }
                }

                // Ghost Preview untuk Clone Stamp tepat di dalam lingkaran kursor kuas
                val ghost = liveCloneGhost
                if (!previewMode && activeTool == EditorTool.BRUSH && brushSettings.mode == BrushMode.CLONE && ghost != null) {
                    val half = ghost.sizePx / 2f
                    drawImage(
                        image = ghost.image,
                        dstOffset = IntOffset((ghost.centerX - half).roundToInt(), (ghost.centerY - half).roundToInt()),
                        dstSize = IntSize(ghost.sizePx, ghost.sizePx)
                    )
                    drawCircle(
                        color = Color.White,
                        radius = half,
                        center = Offset(ghost.centerX, ghost.centerY),
                        style = Stroke(width = 2.5f / zoom)
                    )
                    drawCircle(
                        color = InkoraBlue,
                        radius = half,
                        center = Offset(ghost.centerX, ghost.centerY),
                        style = Stroke(width = 1.3f / zoom)
                    )
                }

                // Pratinjau kotak seleksi in-flight (Pulihkan mode Kotak / Multi Area & Pindai)
                val lr = liveRect
                if (!previewMode && lr != null && (activeTool == EditorTool.REPAIR || activeTool == EditorTool.MULTI)) {
                    val left = min(lr.first.x, lr.second.x)
                    val top = min(lr.first.y, lr.second.y)
                    val rw = abs(lr.second.x - lr.first.x)
                    val rh = abs(lr.second.y - lr.first.y)
                    if (rw > 1f && rh > 1f) {
                        val isMulti = activeTool == EditorTool.MULTI
                        drawRect(
                            color = if (isMulti) InkoraBlue.copy(alpha = 0.14f) else Color(RepairMaskHelper.MASK_COLOR_ARGB),
                            topLeft = Offset(left, top),
                            size = Size(rw, rh)
                        )
                        drawRect(
                            color = if (isMulti) InkoraBlue else Color(0xFFFF345E),
                            topLeft = Offset(left, top),
                            size = Size(rw, rh),
                            style = Stroke(width = 2f / zoom)
                        )
                    }
                }

                // Lapisan 4: Ink / TextLayer (dengan BlendMode & opasitas layer)
                for (layer in layers) {
                    if (!layer.visible) continue
                    val rendered = renderedLayers[layer.id] ?: continue
                    withTransform({
                        translate(left = layer.x.toFloat(), top = layer.y.toFloat())
                        if (layer.angle != 0f) rotate(degrees = layer.angle, pivot = Offset.Zero)
                    }) {
                        drawImage(
                            image = rendered.bitmap.asImageBitmap(),
                            dstOffset = IntOffset(rendered.left.roundToInt(), rendered.top.roundToInt()),
                            dstSize = IntSize(
                                rendered.width.roundToInt().coerceAtLeast(1),
                                rendered.height.roundToInt().coerceAtLeast(1)
                            ),
                            alpha = (layer.opacity.coerceIn(0, 100) / 100f),
                            blendMode = layer.blendMode.toComposeBlendMode()
                        )
                    }
                }
            }

            // Garis arah Directional Inpaint (Smart+) dalam koordinat layar
            val dirOverlay = liveDirectionLine ?: repairSettings.directionLine
            if (!previewMode && activeTool == EditorTool.REPAIR &&
                repairSettings.engineMode == RepairEngineMode.SMART_PLUS && dirOverlay != null
            ) {
                val p0 = imageToScreen(dirOverlay.x0, dirOverlay.y0)
                val p1 = imageToScreen(dirOverlay.x1, dirOverlay.y1)
                val dx = p1.x - p0.x
                val dy = p1.y - p0.y
                val len = hypot(dx, dy)
                if (len > 4f) {
                    drawLine(Color(0xFF0F172A), p0, p1, strokeWidth = 5f, cap = StrokeCap.Round)
                    drawLine(Color(0xFF00E5FF), p0, p1, strokeWidth = 2.6f, cap = StrokeCap.Round)
                    val ang = atan2(dy.toDouble(), dx.toDouble())
                    val headLen = 15f
                    val spreadRad = Math.toRadians(28.0)
                    val h1 = Offset(
                        p1.x - (headLen * cos(ang - spreadRad)).toFloat(),
                        p1.y - (headLen * sin(ang - spreadRad)).toFloat()
                    )
                    val h2 = Offset(
                        p1.x - (headLen * cos(ang + spreadRad)).toFloat(),
                        p1.y - (headLen * sin(ang + spreadRad)).toFloat()
                    )
                    drawLine(Color(0xFF00E5FF), p1, h1, strokeWidth = 2.8f, cap = StrokeCap.Round)
                    drawLine(Color(0xFF00E5FF), p1, h2, strokeWidth = 2.8f, cap = StrokeCap.Round)
                    drawCircle(Color.White, radius = 5f, center = p0)
                    drawCircle(Color(0xFF00E5FF), radius = 3.5f, center = p0)
                }
            }

            // Penanda antrean Multi balon (kontur/kotak tipis + lencana nomor urut 1, 2, 3...)
            if (!previewMode && multiRegions.isNotEmpty()) {
                val badgePaint = android.graphics.Paint(android.graphics.Paint.ANTI_ALIAS_FLAG).apply {
                    color = android.graphics.Color.WHITE
                    textSize = 26f
                    textAlign = android.graphics.Paint.Align.CENTER
                    isFakeBoldText = true
                }
                val fm = badgePaint.fontMetrics
                val textOffsetY = -(fm.ascent + fm.descent) / 2f

                multiRegions.forEachIndexed { idx, reg ->
                    val outline = reg.outline
                    if (outline != null && outline.size >= 6) {
                        val poly = Path().apply {
                            val p0 = imageToScreen(outline[0], outline[1])
                            moveTo(p0.x, p0.y)
                            var k = 2
                            while (k + 1 < outline.size) {
                                val pt = imageToScreen(outline[k], outline[k + 1])
                                lineTo(pt.x, pt.y)
                                k += 2
                            }
                            close()
                        }
                        drawPath(poly, color = InkoraBlue.copy(alpha = 0.10f))
                        drawPath(poly, color = InkoraBlue, style = Stroke(width = 2.5f))
                    } else {
                        val tl = imageToScreen((reg.x - reg.w / 2.0).toFloat(), (reg.y - reg.h / 2.0).toFloat())
                        val br = imageToScreen((reg.x + reg.w / 2.0).toFloat(), (reg.y + reg.h / 2.0).toFloat())
                        val rectSize = Size((br.x - tl.x).coerceAtLeast(2f), (br.y - tl.y).coerceAtLeast(2f))
                        drawRect(InkoraBlue.copy(alpha = 0.10f), topLeft = tl, size = rectSize)
                        drawRect(InkoraBlue, topLeft = tl, size = rectSize, style = Stroke(width = 2.5f))
                    }
                    val center = imageToScreen(reg.x.toFloat(), reg.y.toFloat())
                    drawCircle(InkoraBlue, radius = 18f, center = center)
                    drawCircle(Color.White, radius = 18f, center = center, style = Stroke(width = 2.5f))
                    drawContext.canvas.nativeCanvas.drawText(
                        (idx + 1).toString(),
                        center.x,
                        center.y + textOffsetY,
                        badgePaint
                    )
                }
            }

            // Crosshair penanda titik sumber Clone Stamp (koordinat layar)
            if (!previewMode && activeTool == EditorTool.BRUSH && brushSettings.mode == BrushMode.CLONE) {
                val srcPt = liveCloneSourcePos ?: cloneSource
                if (srcPt != null) {
                    val sc = imageToScreen(srcPt.first, srcPt.second)
                    val arm = 16f
                    drawCircle(Color.White, radius = 11f, center = sc, style = Stroke(width = 4f))
                    drawCircle(InkoraBlue, radius = 11f, center = sc, style = Stroke(width = 2f))
                    drawLine(InkoraInk, Offset(sc.x - arm, sc.y), Offset(sc.x + arm, sc.y), strokeWidth = 2f)
                    drawLine(InkoraInk, Offset(sc.x, sc.y - arm), Offset(sc.x, sc.y + arm), strokeWidth = 2f)
                }
            }

            // Overlay seleksi & handle PanelLayer dalam koordinat layar
            val selPanel = panels.firstOrNull { it.id == selectedPanelId && it.visible }
            if (!previewMode && selPanel != null && activeTool == EditorTool.SELECT) {
                val tl = imageToScreen((selPanel.x - selPanel.w * 0.5).toFloat() - 4f, (selPanel.y - selPanel.h * 0.5).toFloat() - 4f)
                val br = imageToScreen((selPanel.x + selPanel.w * 0.5).toFloat() + 4f, (selPanel.y + selPanel.h * 0.5).toFloat() + 4f)
                drawRect(
                    color = Color(0xFF00E5FF),
                    topLeft = tl,
                    size = Size((br.x - tl.x).coerceAtLeast(4f), (br.y - tl.y).coerceAtLeast(4f)),
                    style = Stroke(width = 2.5f, pathEffect = PathEffect.dashPathEffect(floatArrayOf(10f, 6f)))
                )
                val resizePt = Offset(br.x + 2f, br.y + 2f)
                drawCircle(Color.White, radius = 13f, center = resizePt)
                drawCircle(Color(0xFF0EA5E9), radius = 13f, center = resizePt, style = Stroke(width = 3.5f))
            }

            // Overlay seleksi & handle TextLayer dalam koordinat layar
            val sel = layers.firstOrNull { it.id == selectedLayerId && it.visible }
            if (!previewMode && sel != null && activeTool == EditorTool.SELECT) {
                val rendered = renderedLayers[sel.id]
                val contentH = rendered?.contentHeight ?: (sel.size * 1.3)
                val rad = Math.toRadians(sel.angle.toDouble())
                val cosA = cos(rad).toFloat()
                val sinA = sin(rad).toFloat()

                fun toScreen(lx: Float, ly: Float): Offset {
                    val rx = sel.x.toFloat() + lx * cosA - ly * sinA
                    val ry = sel.y.toFloat() + lx * sinA + ly * cosA
                    return Offset(panX + rx * zoom, panY + ry * zoom)
                }

                if (sel.quad != null) {
                    val corners = textRenderer.warpCornersLocal(sel, contentH).map { toScreen(it.first, it.second) }
                    val poly = Path().apply {
                        moveTo(corners[0].x, corners[0].y)
                        for (i in 1 until 4) lineTo(corners[i].x, corners[i].y)
                        close()
                    }
                    drawPath(
                        path = poly,
                        color = InkoraBlue,
                        style = Stroke(width = 2.5f, pathEffect = PathEffect.dashPathEffect(floatArrayOf(12f, 8f)))
                    )
                    corners.forEach { pt ->
                        drawCircle(Color.White, radius = 14f, center = pt)
                        drawCircle(InkoraBlue, radius = 14f, center = pt, style = Stroke(width = 3.5f))
                    }
                } else {
                    val hw = ((sel.w * sel.horizontalScale) / 2.0).toFloat() + 6f
                    val hh = (contentH / 2.0).toFloat() + 6f
                    val pts = listOf(
                        toScreen(-hw, -hh),
                        toScreen(hw, -hh),
                        toScreen(hw, hh),
                        toScreen(-hw, hh)
                    )
                    val boxPath = Path().apply {
                        moveTo(pts[0].x, pts[0].y)
                        for (i in 1 until 4) lineTo(pts[i].x, pts[i].y)
                        close()
                    }
                    drawPath(boxPath, color = InkoraBlue, style = Stroke(width = 2.5f))

                    val resizePt = toScreen(hw + 2f, hh + 2f)
                    drawCircle(Color.White, radius = 13f, center = resizePt)
                    drawCircle(InkoraBlue, radius = 13f, center = resizePt, style = Stroke(width = 3f))

                    val topMid = toScreen(0f, -hh)
                    val rotPt = toScreen(0f, -hh - 36f / zoom)
                    drawLine(InkoraBlue, start = topMid, end = rotPt, strokeWidth = 2.5f)
                    drawCircle(Color.White, radius = 12f, center = rotPt)
                    drawCircle(InkoraBlue, radius = 12f, center = rotPt, style = Stroke(width = 3f))
                }
            }
        }

        // Kaca pembesar Pipet 11×11 piksel melayang saat menyentuh/menyeret
        val loupe = activeLoupeSample
        if (activeTool == EditorTool.EYEDROPPER && loupe != null) {
            EyedropperLoupeOverlay(
                sample = loupe,
                fingerScreenPos = activeLoupeScreenPos,
                viewportW = viewportW,
                viewportH = viewportH
            )
        }

        // Scrollbar vertikal interaktif (bisa ditarik 1 jempol di semua mode tanpa memicu alat kanvas)
        val scaledH = imgH * zoom
        if (viewportH > 0f && scaledH > viewportH + 4f) {
            val density = LocalDensity.current
            var trackHeightPx by remember { mutableFloatStateOf(0f) }
            var draggingThumb by remember { mutableStateOf(false) }
            val latestZoomForScroll by rememberUpdatedState(zoom)
            val latestViewportH by rememberUpdatedState(viewportH)

            val thumbFrac = CanvasViewportMath.thumbFraction(viewportH, scaledH)
            val scrollFrac = CanvasViewportMath.verticalScrollFraction(panY, viewportH, scaledH)
            val minThumbPx = with(density) { 40.dp.toPx() }
            val thumbPx = if (trackHeightPx > 0f) (trackHeightPx * thumbFrac).coerceIn(minThumbPx, trackHeightPx) else minThumbPx
            val maxThumbOffsetPx = (trackHeightPx - thumbPx).coerceAtLeast(0f)
            val thumbOffsetPx = (scrollFrac * maxThumbOffsetPx).coerceIn(0f, maxThumbOffsetPx)

            Box(
                modifier = Modifier
                    .align(Alignment.CenterEnd)
                    .fillMaxHeight()
                    .padding(end = 10.dp, top = 12.dp, bottom = 12.dp)
                    .width(28.dp)
                    .onSizeChanged { trackHeightPx = it.height.toFloat() }
                    .pointerInput(pageId, imgH) {
                        awaitEachGesture {
                            val down = awaitFirstDown(requireUnconsumed = false)
                            down.consume()
                            draggingThumb = true
                            try {
                                fun updateFromY(yPx: Float) {
                                    val sh = imgH * latestZoomForScroll
                                    val vh = latestViewportH
                                    val tf = CanvasViewportMath.thumbFraction(vh, sh)
                                    val tPx = (trackHeightPx * tf).coerceIn(minThumbPx, trackHeightPx)
                                    val travel = (trackHeightPx - tPx).coerceAtLeast(1f)
                                    val frac = ((yPx - tPx / 2f) / travel).coerceIn(0f, 1f)
                                    val newPanY = CanvasViewportMath.panYFromScrollFraction(frac, vh, sh)
                                    applyClampedPan(panX, newPanY)
                                }
                                updateFromY(down.position.y)
                                while (true) {
                                    val ev = awaitPointerEvent()
                                    val active = ev.changes.firstOrNull { it.pressed } ?: break
                                    active.consume()
                                    updateFromY(active.position.y)
                                }
                            } finally {
                                draggingThumb = false
                            }
                        }
                    },
                contentAlignment = Alignment.TopEnd
            ) {
                if (trackHeightPx > 0f) {
                    val thumbAlpha = when {
                        draggingThumb -> 0.80f
                        previewMode -> 0.22f
                        else -> 0.50f
                    }
                    Surface(
                        color = InkoraInk.copy(alpha = thumbAlpha),
                        shape = RoundedCornerShape(99.dp),
                        border = BorderStroke(1.dp, Color.White.copy(alpha = if (previewMode && !draggingThumb) 0.35f else 0.75f)),
                        modifier = Modifier
                            .offset { IntOffset(0, thumbOffsetPx.roundToInt()) }
                            .width(if (draggingThumb) 7.dp else 5.dp)
                            .height(with(density) { thumbPx.toDp() })
                    ) {}
                }
            }
        }

        // Toggle cepat "Geser" (pan sementara 1 jari) khusus alat seret (Pulihkan, Kuas, Multi Area/Pindai)
        if (isDragTool) {
            Surface(
                shape = RoundedCornerShape(20.dp),
                shadowElevation = 5.dp,
                color = if (panOverrideMode) InkoraBlue else Color.White,
                border = if (panOverrideMode) null else BorderStroke(1.dp, Color(0xFFCBD5E1)),
                modifier = Modifier
                    .align(Alignment.TopEnd)
                    .padding(top = 10.dp, end = 42.dp)
                    .clip(RoundedCornerShape(20.dp))
                    .clickable(onClick = onTogglePanOverride)
            ) {
                Row(
                    modifier = Modifier.padding(horizontal = 12.dp, vertical = 7.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(5.dp)
                ) {
                    Icon(
                        imageVector = Icons.Default.PanTool,
                        contentDescription = "Mode Geser",
                        tint = if (panOverrideMode) Color.White else InkoraInk,
                        modifier = Modifier.size(16.dp)
                    )
                    Text(
                        text = "Geser",
                        style = MaterialTheme.typography.labelMedium,
                        fontWeight = if (panOverrideMode) FontWeight.Bold else FontWeight.SemiBold,
                        color = if (panOverrideMode) Color.White else InkoraInk
                    )
                }
            }
        }
    }
}
