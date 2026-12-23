package id.impura.inkora.ui.editor

import android.graphics.Bitmap
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.foundation.gestures.calculateCentroid
import androidx.compose.foundation.gestures.calculatePan
import androidx.compose.foundation.gestures.calculateZoom
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.PathEffect
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.drawscope.withTransform
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.platform.LocalViewConfiguration
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.IntSize
import id.impura.inkora.editor.EditorTool
import id.impura.inkora.editor.TextLayer
import id.impura.inkora.ui.theme.InkoraBlue
import id.impura.inkora.ui.theme.InkoraStage
import kotlin.math.abs
import kotlin.math.atan2
import kotlin.math.cos
import kotlin.math.hypot
import kotlin.math.min
import kotlin.math.roundToInt
import kotlin.math.sin

private const val SAFE_GPU_TILE_SIZE = 2048
private const val HANDLE_HIT_RADIUS_PX = 44f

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
    QUAD_CORNER
}

/**
 * Kanvas 3 lapisan (`base`, `ink`, serta slot `mask` untuk Fase 3B) di atas panggung `#EBEDF3` bertitik.
 *
 * Mendukung pinch-to-zoom & pan 2 jari dengan pembatalan otomatis aksi 1 jari saat jari ke-2 menyentuh,
 * ketuk balon (`Bersih`), tambah teks (`Teks`), serta pilih/geser/resize/rotasi & 4 sudut perspektif.
 */
@Composable
fun EditorCanvas(
    baseBitmap: Bitmap,
    bitmapRevision: Int,
    maskOverlay: Bitmap?,
    layers: List<TextLayer>,
    renderedLayers: Map<String, RenderedTextBitmap>,
    selectedLayerId: String?,
    activeTool: EditorTool,
    textRenderer: TextRenderer,
    onSelectLayer: (String?) -> Unit,
    onCleanTap: (Double, Double) -> Unit,
    onAddTextTap: (Double, Double) -> Unit,
    onUpdateLayerLive: (TextLayer, coalesceKey: String) -> Unit,
    onRequestReflow: (String) -> Unit,
    modifier: Modifier = Modifier
) {
    val displayTiles = remember(baseBitmap, bitmapRevision) { sliceBitmapForGpu(baseBitmap) }
    val maskImage = remember(maskOverlay) { maskOverlay?.asImageBitmap() }

    var viewportW by remember { mutableFloatStateOf(0f) }
    var viewportH by remember { mutableFloatStateOf(0f) }
    var zoom by remember { mutableFloatStateOf(1f) }
    var panX by remember { mutableFloatStateOf(0f) }
    var panY by remember { mutableFloatStateOf(0f) }

    // Fit otomatis ketika gambar berganti atau ukuran viewport pertama kali diketahui
    LaunchedEffect(baseBitmap, viewportW, viewportH) {
        if (viewportW > 0f && viewportH > 0f) {
            val fit = min(
                (viewportW - 32f) / baseBitmap.width.toFloat(),
                (viewportH - 32f) / baseBitmap.height.toFloat()
            ).coerceIn(0.15f, 4f)
            zoom = fit
            panX = (viewportW - baseBitmap.width * fit) / 2f
            panY = (viewportH - baseBitmap.height * fit) / 2f
        }
    }

    val touchSlop = LocalViewConfiguration.current.touchSlop
    val latestLayers by rememberUpdatedState(layers)
    val latestRendered by rememberUpdatedState(renderedLayers)
    val latestSelectedId by rememberUpdatedState(selectedLayerId)
    val latestTool by rememberUpdatedState(activeTool)
    val latestOnSelect by rememberUpdatedState(onSelectLayer)
    val latestOnClean by rememberUpdatedState(onCleanTap)
    val latestOnAddText by rememberUpdatedState(onAddTextTap)
    val latestOnUpdate by rememberUpdatedState(onUpdateLayerLive)
    val latestOnReflow by rememberUpdatedState(onRequestReflow)

    fun screenToImage(pt: Offset): Offset = Offset((pt.x - panX) / zoom, (pt.y - panY) / zoom)
    fun imageToScreen(ix: Float, iy: Float): Offset = Offset(panX + ix * zoom, panY + iy * zoom)

    Box(
        modifier = modifier
            .fillMaxSize()
            .background(InkoraStage)
            .onSizeChanged { size ->
                viewportW = size.width.toFloat()
                viewportH = size.height.toFloat()
            }
            .pointerInput(baseBitmap) {
                awaitEachGesture {
                    val firstDown = awaitFirstDown(requireUnconsumed = false)
                    val startScreen = firstDown.position
                    val startImg = screenToImage(startScreen)

                    var multiTouchActive = false
                    var movedBeyondSlop = false
                    var dragMode = DragMode.NONE
                    var quadCornerIdx = -1
                    var dragStartLayer: TextLayer? = null
                    var dragStartQuad: DoubleArray? = null
                    var dragBoxW = 1.0
                    var dragBoxH = 1.0
                    var startAngleRad = 0.0

                    // Tentukan target aksi 1 jari saat mode SELECT
                    if (latestTool == EditorTool.SELECT) {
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
                                val halfW = (sel.w / 2.0).toFloat()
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

                        if (dragMode == DragMode.NONE) {
                            // Hit-test badan layer dari atas ke bawah
                            val hit = latestLayers.asReversed().firstOrNull { l ->
                                if (!l.visible) return@firstOrNull false
                                val rendered = latestRendered[l.id]
                                val halfW = (l.w * 0.55).coerceAtLeast(24.0)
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
                                if (hit.id != latestSelectedId) {
                                    latestOnSelect(hit.id)
                                }
                            }
                        }
                    }

                    while (true) {
                        val event = awaitPointerEvent()
                        val pressed = event.changes.filter { it.pressed }
                        if (pressed.isEmpty()) break

                        if (pressed.size >= 2) {
                            // Begitu jari ke-2 menyentuh layar, batalkan aksi 1 jari dan jalankan pinch/pan
                            if (!multiTouchActive) {
                                multiTouchActive = true
                                dragMode = DragMode.NONE
                            }
                            val zoomChange = event.calculateZoom()
                            val panChange = event.calculatePan()
                            val centroid = event.calculateCentroid(useCurrent = false)
                            if (zoomChange != 1f || panChange != Offset.Zero) {
                                val oldZoom = zoom
                                val newZoom = (oldZoom * zoomChange).coerceIn(0.15f, 8f)
                                val ratio = newZoom / oldZoom
                                panX = centroid.x - (centroid.x - panX) * ratio + panChange.x
                                panY = centroid.y - (centroid.y - panY) * ratio + panChange.y
                                zoom = newZoom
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
                        val totalDist = hypot(curScreen.x - startScreen.x, curScreen.y - startScreen.y)
                        if (!movedBeyondSlop && totalDist > touchSlop) {
                            movedBeyondSlop = true
                        }

                        if (movedBeyondSlop) {
                            val orig = dragStartLayer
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
                                        val newW = (orig.w + localDx * 2.0).coerceIn(40.0, baseBitmap.width.toDouble())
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
                                    DragMode.NONE -> Unit
                                }
                                change.consume()
                            } else if (latestTool == EditorTool.SELECT) {
                                // Geser kanvas 1 jari saat tidak mengenai layer
                                val delta = change.position - change.previousPosition
                                panX += delta.x
                                panY += delta.y
                                change.consume()
                            }
                        }
                    }

                    // Selesai gesture: jika tidak ada multi-touch dan tidak melewati touchSlop -> ketuk tunggal
                    if (!multiTouchActive && !movedBeyondSlop) {
                        val ix = startImg.x.toDouble()
                        val iy = startImg.y.toDouble()
                        val insideImage = ix >= 0.0 && iy >= 0.0 && ix < baseBitmap.width && iy < baseBitmap.height
                        when (latestTool) {
                            EditorTool.CLEAN -> if (insideImage) latestOnClean(ix, iy)
                            EditorTool.TEXT -> if (insideImage) latestOnAddText(ix, iy)
                            EditorTool.SELECT -> {
                                if (dragStartLayer == null) {
                                    latestOnSelect(null)
                                }
                            }
                        }
                    } else if (dragMode == DragMode.RESIZE_WIDTH && dragStartLayer != null) {
                        latestOnReflow(dragStartLayer.id)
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

                // Lapisan 2: Slot mask overlay (siap Fase 3B kuas repair)
                if (maskImage != null) {
                    drawImage(
                        image = maskImage,
                        dstOffset = IntOffset.Zero,
                        dstSize = IntSize(baseBitmap.width, baseBitmap.height),
                        alpha = 0.65f
                    )
                }

                // Lapisan 3: Ink / TextLayer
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
                            alpha = (layer.opacity.coerceIn(0, 100) / 100f)
                        )
                    }
                }
            }

            // Overlay seleksi & handle dalam koordinat layar agar ukuran tombol selalu konsisten
            val sel = layers.firstOrNull { it.id == selectedLayerId && it.visible }
            if (sel != null) {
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
                    val hw = (sel.w / 2.0).toFloat() + 6f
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

                    // Handle resize kanan-bawah
                    val resizePt = toScreen(hw + 2f, hh + 2f)
                    drawCircle(Color.White, radius = 13f, center = resizePt)
                    drawCircle(InkoraBlue, radius = 13f, center = resizePt, style = Stroke(width = 3f))

                    // Handle rotasi atas-tengah
                    val topMid = toScreen(0f, -hh)
                    val rotPt = toScreen(0f, -hh - 36f / zoom)
                    drawLine(InkoraBlue, start = topMid, end = rotPt, strokeWidth = 2.5f)
                    drawCircle(Color.White, radius = 12f, center = rotPt)
                    drawCircle(InkoraBlue, radius = 12f, center = rotPt, style = Stroke(width = 3f))
                }
            }
        }
    }
}
