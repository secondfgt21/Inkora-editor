package id.impura.inkora.ui.editor

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.AutoFixNormal
import androidx.compose.material.icons.filled.Brush
import androidx.compose.material.icons.filled.Check
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.Colorize
import androidx.compose.material.icons.filled.ContentCopy
import androidx.compose.material.icons.filled.CropFree
import androidx.compose.material.icons.filled.MyLocation
import androidx.compose.material.icons.filled.Tune
import androidx.compose.material.icons.filled.Visibility
import androidx.compose.material3.AssistChip
import androidx.compose.material3.Button
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FilterChip
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Slider
import androidx.compose.material3.Surface
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.dp
import id.impura.inkora.editor.BrushMode
import id.impura.inkora.editor.BrushSettings
import id.impura.inkora.editor.LoupeSample
import id.impura.inkora.editor.RepairMaskHelper
import id.impura.inkora.editor.RepairSelectionShape
import id.impura.inkora.editor.RepairSettings
import id.impura.inkora.nativebridge.RepairMethod
import id.impura.inkora.nativebridge.RepairTargetMode
import id.impura.inkora.ui.theme.InkoraBlue
import id.impura.inkora.ui.theme.InkoraBorder
import id.impura.inkora.ui.theme.InkoraInk
import id.impura.inkora.ui.theme.InkoraMuted
import id.impura.inkora.ui.theme.InkoraShade
import kotlin.math.roundToInt

fun repairModeLabel(mode: RepairTargetMode): String = when (mode) {
    RepairTargetMode.ALL -> "Seluruh sapuan"
    RepairTargetMode.OUTLINE_WHITE -> "Huruf bertepi putih"
    RepairTargetMode.OUTLINE_BLACK -> "Huruf bertepi hitam"
    RepairTargetMode.DARK -> "Teks gelap"
    RepairTargetMode.LIGHT -> "Teks terang"
}

fun repairMethodLabel(method: RepairMethod): String = when (method) {
    RepairMethod.AUTO -> "Otomatis"
    RepairMethod.TEXTURE -> "Pola/Tekstur"
    RepairMethod.LINE -> "Garis"
    RepairMethod.GRADIENT -> "Gradasi"
}

/** Pilihan item untuk [InkoraSegmentedControl]. */
data class SegmentedOption<T>(
    val value: T,
    val label: String,
    val icon: androidx.compose.ui.graphics.vector.ImageVector? = null
)

/**
 * **Segmented Control** tegas bergaya Inkora untuk pilihan saling eksklusif
 * (`Standar | Smart Repair`, `Kuas | Kotak`, `Cat | Kloning`, `Ketuk | Area | Pindai`).
 */
@Composable
fun <T> InkoraSegmentedControl(
    options: List<SegmentedOption<T>>,
    selected: T,
    onSelect: (T) -> Unit,
    modifier: Modifier = Modifier
) {
    Row(
        modifier = modifier
            .clip(RoundedCornerShape(20.dp))
            .background(Color(0xFFE8ECF4))
            .padding(3.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(2.dp)
    ) {
        options.forEach { opt ->
            val active = opt.value == selected
            Row(
                modifier = Modifier
                    .clip(RoundedCornerShape(17.dp))
                    .background(if (active) InkoraBlue else Color.Transparent)
                    .clickable { onSelect(opt.value) }
                    .padding(horizontal = 11.dp, vertical = 6.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(4.dp)
            ) {
                if (opt.icon != null) {
                    Icon(
                        imageVector = opt.icon,
                        contentDescription = null,
                        tint = if (active) Color.White else Color(0xFF475569),
                        modifier = Modifier.size(15.dp)
                    )
                }
                Text(
                    text = opt.label,
                    style = MaterialTheme.typography.labelMedium,
                    fontWeight = if (active) FontWeight.Bold else FontWeight.Medium,
                    color = if (active) Color.White else Color(0xFF475569),
                    maxLines = 1
                )
            }
        }
    }
}

/**
 * **Toggle Chip** tegas untuk opsi on/off (`Timpa teks`, `Auto Ink`, `Gabungkan`, `Pilih sumber`, `RTL/LTR`).
 */
@Composable
fun InkoraToggleChip(
    label: String,
    checked: Boolean,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
    icon: androidx.compose.ui.graphics.vector.ImageVector? = null
) {
    val bg = if (checked) Color(0xFFE0E8FF) else Color.White
    val borderColor = if (checked) InkoraBlue else Color(0xFFCBD5E1)
    val borderWidth = if (checked) 1.5.dp else 1.dp
    val contentColor = if (checked) InkoraBlue else Color(0xFF475569)

    Row(
        modifier = modifier
            .clip(RoundedCornerShape(18.dp))
            .background(bg)
            .border(borderWidth, borderColor, RoundedCornerShape(18.dp))
            .clickable(onClick = onClick)
            .padding(horizontal = 11.dp, vertical = 6.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(4.dp)
    ) {
        if (checked) {
            Icon(
                imageVector = Icons.Default.Check,
                contentDescription = null,
                tint = contentColor,
                modifier = Modifier.size(14.dp)
            )
        } else if (icon != null) {
            Icon(
                imageVector = icon,
                contentDescription = null,
                tint = contentColor,
                modifier = Modifier.size(14.dp)
            )
        }
        Text(
            text = label,
            style = MaterialTheme.typography.labelMedium,
            fontWeight = if (checked) FontWeight.Bold else FontWeight.Medium,
            color = contentColor,
            maxLines = 1
        )
    }
}

/**
 * Bar cepat untuk alat **Pulihkan** (Smart Repair Manual):
 * pilih Kuas/Kotak, toggle Auto Ink, toggle Gabungkan, Opsi, tombol Terapkan/Hapus seleksi, serta *Tahan untuk lihat awal*.
 */
@Composable
fun RepairQuickBar(
    settings: RepairSettings,
    hasPendingMask: Boolean,
    hasLastRepair: Boolean,
    autoInkPickMode: Boolean,
    onSettingsChange: (RepairSettings) -> Unit,
    onToggleAutoInkPick: () -> Unit,
    onOpenOptions: () -> Unit,
    onClearMask: () -> Unit,
    onApplyRepair: () -> Unit,
    onPeekOriginalChanged: (Boolean) -> Unit,
    onDismissLastRepair: () -> Unit
) {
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
                    SegmentedOption(RepairSelectionShape.BRUSH, "Kuas", Icons.Default.Brush),
                    SegmentedOption(RepairSelectionShape.RECT, "Kotak", Icons.Default.CropFree)
                ),
                selected = if (autoInkPickMode) null else settings.shape,
                onSelect = { shape ->
                    if (shape != null) {
                        if (autoInkPickMode) onToggleAutoInkPick()
                        onSettingsChange(settings.copy(shape = shape))
                    }
                }
            )
            InkoraToggleChip(
                label = "Auto Ink",
                checked = autoInkPickMode,
                icon = Icons.Default.AutoFixNormal,
                onClick = onToggleAutoInkPick
            )
            InkoraToggleChip(
                label = "Gabungkan",
                checked = settings.combineStrokes,
                onClick = { onSettingsChange(settings.copy(combineStrokes = !settings.combineStrokes)) }
            )
            AssistChip(
                onClick = onOpenOptions,
                leadingIcon = { Icon(Icons.Default.Tune, contentDescription = null, modifier = Modifier.size(16.dp)) },
                label = { Text("${repairMethodLabel(settings.method)} • Opsi") }
            )
        }

        if (hasPendingMask) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(8.dp),
                verticalAlignment = Alignment.CenterVertically
            ) {
                OutlinedButton(
                    onClick = onClearMask,
                    modifier = Modifier.weight(1f)
                ) {
                    Text("Bersihkan seleksi")
                }
                Button(
                    onClick = onApplyRepair,
                    modifier = Modifier.weight(1f)
                ) {
                    Icon(Icons.Default.Check, contentDescription = null, modifier = Modifier.size(16.dp))
                    Spacer(Modifier.width(4.dp))
                    Text("Terapkan")
                }
            }
        } else if (hasLastRepair) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(8.dp),
                verticalAlignment = Alignment.CenterVertically
            ) {
                Surface(
                    shape = RoundedCornerShape(20.dp),
                    color = InkoraBlue,
                    modifier = Modifier
                        .weight(1f)
                        .pointerInput(Unit) {
                            detectTapGestures(
                                onPress = {
                                    onPeekOriginalChanged(true)
                                    try {
                                        tryAwaitRelease()
                                    } finally {
                                        onPeekOriginalChanged(false)
                                    }
                                }
                            )
                        }
                ) {
                    Row(
                        modifier = Modifier.padding(horizontal = 14.dp, vertical = 9.dp),
                        horizontalArrangement = Arrangement.Center,
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Icon(
                            Icons.Default.Visibility,
                            contentDescription = null,
                            tint = Color.White,
                            modifier = Modifier.size(18.dp)
                        )
                        Spacer(Modifier.width(6.dp))
                        Text(
                            "Tahan untuk lihat awal",
                            color = Color.White,
                            style = MaterialTheme.typography.labelLarge
                        )
                    }
                }
                IconButton(onClick = onDismissLastRepair, modifier = Modifier.size(36.dp)) {
                    Icon(Icons.Default.Close, contentDescription = "Tutup perbandingan")
                }
            }
        }
    }
}

/**
 * Sheet pengaturan lengkap Smart Repair (`Pulihkan`).
 */
@OptIn(ExperimentalMaterial3Api::class, ExperimentalLayoutApi::class)
@Composable
fun RepairOptionsSheet(
    settings: RepairSettings,
    hasPendingMask: Boolean,
    onSettingsChange: (RepairSettings) -> Unit,
    onApplyRepair: () -> Unit,
    onDismiss: () -> Unit
) {
    ModalBottomSheet(onDismissRequest = onDismiss) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .navigationBarsPadding()
                .verticalScroll(rememberScrollState())
                .padding(horizontal = 20.dp, vertical = 8.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp)
        ) {
            Text("Opsi Smart Repair (Pulihkan)", style = MaterialTheme.typography.titleMedium)

            // Metode Inpainting (4)
            Text("Metode Pemulihan", style = MaterialTheme.typography.labelLarge)
            FlowRow(horizontalArrangement = Arrangement.spacedBy(6.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                RepairMethod.entries.forEach { method ->
                    FilterChip(
                        selected = settings.method == method,
                        onClick = { onSettingsChange(settings.copy(method = method)) },
                        label = { Text(repairMethodLabel(method)) }
                    )
                }
            }

            // Mode Seleksi (Kuas / Kotak)
            if (settings.shape == RepairSelectionShape.BRUSH) {
                Text("Ukuran kuas seleksi: ${settings.brushSize} px", style = MaterialTheme.typography.bodySmall)
                Slider(
                    value = settings.brushSize.toFloat(),
                    onValueChange = { onSettingsChange(settings.copy(brushSize = it.roundToInt())) },
                    valueRange = 4f..220f
                )
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.SpaceBetween
                ) {
                    Column(modifier = Modifier.weight(1f)) {
                        Text("Gabungkan sapuan", style = MaterialTheme.typography.bodyMedium)
                        Text(
                            "Kumpulkan beberapa coretan lalu tekan Terapkan",
                            style = MaterialTheme.typography.bodySmall,
                            color = InkoraMuted
                        )
                    }
                    Switch(
                        checked = settings.combineStrokes,
                        onCheckedChange = { onSettingsChange(settings.copy(combineStrokes = it)) }
                    )
                }
            }

            HorizontalDivider(color = InkoraBorder)

            // 5 Filter Target Piksel
            Text("Filter Target Piksel", style = MaterialTheme.typography.labelLarge)
            FlowRow(horizontalArrangement = Arrangement.spacedBy(6.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                RepairTargetMode.entries.forEach { mode ->
                    FilterChip(
                        selected = settings.mode == mode,
                        onClick = { onSettingsChange(settings.copy(mode = mode)) },
                        label = { Text(repairModeLabel(mode)) }
                    )
                }
            }

            if (settings.mode != RepairTargetMode.ALL) {
                val isOutline = settings.mode == RepairTargetMode.OUTLINE_WHITE ||
                    settings.mode == RepairTargetMode.OUTLINE_BLACK
                Text(
                    if (isOutline) "Toleransi tepi: ${settings.threshold.roundToInt()}" else "Kontras minimum: ${settings.threshold.roundToInt()}",
                    style = MaterialTheme.typography.bodySmall
                )
                Slider(
                    value = settings.threshold,
                    onValueChange = { onSettingsChange(settings.copy(threshold = it)) },
                    valueRange = if (isOutline) 5f..125f else 8f..160f
                )
                if (isOutline) {
                    Text("Penutup celah (seal): ${settings.seal} px", style = MaterialTheme.typography.bodySmall)
                    Slider(
                        value = settings.seal.toFloat(),
                        onValueChange = { onSettingsChange(settings.copy(seal = it.roundToInt())) },
                        valueRange = 0f..22f
                    )
                }
            }

            Text("Perluas seleksi (spread): ${settings.spread} px", style = MaterialTheme.typography.bodySmall)
            Slider(
                value = settings.spread.toFloat(),
                onValueChange = { onSettingsChange(settings.copy(spread = it.roundToInt())) },
                valueRange = 0f..24f
            )

            if (hasPendingMask) {
                Button(
                    onClick = {
                        onDismiss()
                        onApplyRepair()
                    },
                    modifier = Modifier.fillMaxWidth()
                ) {
                    Text("Terapkan Pemulihan")
                }
            }
            Spacer(Modifier.height(12.dp))
        }
    }
}

/**
 * Bar cepat untuk alat **Kuas** (Cat Solid & Kloning / Clone Stamp).
 */
@Composable
fun BrushQuickBar(
    settings: BrushSettings,
    cloneSource: Pair<Float, Float>?,
    pickingCloneSource: Boolean,
    onSettingsChange: (BrushSettings) -> Unit,
    onOpenColorPicker: () -> Unit,
    onPickEyedropper: () -> Unit,
    onTogglePickCloneSource: () -> Unit,
    onOpenOptions: () -> Unit
) {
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
                SegmentedOption(BrushMode.PAINT, "Cat", Icons.Default.Brush),
                SegmentedOption(BrushMode.CLONE, "Kloning", Icons.Default.ContentCopy)
            ),
            selected = settings.mode,
            onSelect = { onSettingsChange(settings.copy(mode = it)) }
        )

        if (settings.mode == BrushMode.PAINT) {
            Row(
                modifier = Modifier
                    .clip(RoundedCornerShape(18.dp))
                    .border(1.dp, InkoraBorder, RoundedCornerShape(18.dp))
                    .background(Color.White)
                    .clickable(onClick = onOpenColorPicker)
                    .padding(horizontal = 10.dp, vertical = 6.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(6.dp)
            ) {
                Box(
                    modifier = Modifier
                        .size(16.dp)
                        .clip(CircleShape)
                        .background(Color(settings.colorArgb))
                        .border(1.dp, InkoraBorder, CircleShape)
                )
                Text(argbToHex(settings.colorArgb), style = MaterialTheme.typography.bodySmall)
            }
            AssistChip(
                onClick = onPickEyedropper,
                leadingIcon = { Icon(Icons.Default.Colorize, contentDescription = null, modifier = Modifier.size(16.dp)) },
                label = { Text("Pipet") }
            )
        } else {
            InkoraToggleChip(
                label = when {
                    pickingCloneSource -> "Ketuk kanvas..."
                    cloneSource != null -> "Sumber (${cloneSource.first.roundToInt()},${cloneSource.second.roundToInt()})"
                    else -> "Pilih sumber"
                },
                checked = pickingCloneSource,
                icon = Icons.Default.MyLocation,
                onClick = onTogglePickCloneSource
            )
        }

        AssistChip(
            onClick = onOpenOptions,
            leadingIcon = { Icon(Icons.Default.Tune, contentDescription = null, modifier = Modifier.size(16.dp)) },
            label = { Text("${settings.size}px") }
        )
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun BrushOptionsSheet(
    settings: BrushSettings,
    onSettingsChange: (BrushSettings) -> Unit,
    onOpenColorPicker: () -> Unit,
    onPickEyedropper: () -> Unit,
    onDismiss: () -> Unit
) {
    ModalBottomSheet(onDismissRequest = onDismiss) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .navigationBarsPadding()
                .padding(horizontal = 20.dp, vertical = 8.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp)
        ) {
            Text(
                if (settings.mode == BrushMode.PAINT) "Opsi Kuas Cat" else "Opsi Kuas Kloning",
                style = MaterialTheme.typography.titleMedium
            )

            Text("Ukuran kuas: ${settings.size} px", style = MaterialTheme.typography.bodySmall)
            Slider(
                value = settings.size.toFloat(),
                onValueChange = { onSettingsChange(settings.copy(size = it.roundToInt())) },
                valueRange = 2f..180f
            )

            Text("Opasitas: ${settings.opacity}%", style = MaterialTheme.typography.bodySmall)
            Slider(
                value = settings.opacity.toFloat(),
                onValueChange = { onSettingsChange(settings.copy(opacity = it.roundToInt())) },
                valueRange = 10f..100f
            )

            if (settings.mode == BrushMode.PAINT) {
                Text("Kelembutan tepi: ${settings.softness}%", style = MaterialTheme.typography.bodySmall)
                Slider(
                    value = settings.softness.toFloat(),
                    onValueChange = { onSettingsChange(settings.copy(softness = it.roundToInt())) },
                    valueRange = 0f..100f
                )
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    OutlinedButton(
                        onClick = {
                            onDismiss()
                            onOpenColorPicker()
                        },
                        modifier = Modifier.weight(1f)
                    ) {
                        Text("Pilih Warna")
                    }
                    OutlinedButton(
                        onClick = {
                            onDismiss()
                            onPickEyedropper()
                        },
                        modifier = Modifier.weight(1f)
                    ) {
                        Icon(Icons.Default.Colorize, contentDescription = null, modifier = Modifier.size(16.dp))
                        Spacer(Modifier.width(4.dp))
                        Text("Pipet 11×11")
                    }
                }
            }
            Spacer(Modifier.height(12.dp))
        }
    }
}

/**
 * Kaca pembesar melayang (*Loupe*) **11×11 piksel** untuk alat **Pipet**.
 * Otomatis ditempatkan di atas jari (atau di bawah bila dekat tepi atas) agar tidak tertutup jempol.
 */
@Composable
fun EyedropperLoupeOverlay(
    sample: LoupeSample,
    fingerScreenPos: Offset,
    viewportW: Float,
    viewportH: Float
) {
    val density = LocalDensity.current
    val loupeSizePx = with(density) { 121.dp.toPx() }
    val totalH = with(density) { 154.dp.toPx() }
    val marginPx = with(density) { 8.dp.toPx() }
    val fingerGapPx = with(density) { 36.dp.toPx() }

    val x = (fingerScreenPos.x - loupeSizePx / 2f).coerceIn(marginPx, (viewportW - loupeSizePx - marginPx).coerceAtLeast(marginPx))
    val y = if (fingerScreenPos.y < totalH + fingerGapPx) {
        (fingerScreenPos.y + fingerGapPx).coerceAtMost((viewportH - totalH - marginPx).coerceAtLeast(marginPx))
    } else {
        (fingerScreenPos.y - totalH - fingerGapPx).coerceAtLeast(marginPx)
    }

    Surface(
        shape = RoundedCornerShape(14.dp),
        shadowElevation = 8.dp,
        color = Color.White,
        modifier = Modifier
            .offset { IntOffset(x.roundToInt(), y.roundToInt()) }
            .border(2.5.dp, Color(sample.centerArgb), RoundedCornerShape(14.dp))
    ) {
        Column(
            horizontalAlignment = Alignment.CenterHorizontally,
            modifier = Modifier.padding(4.dp)
        ) {
            Canvas(
                modifier = Modifier
                    .size(110.dp)
                    .clip(RoundedCornerShape(10.dp))
            ) {
                val n = RepairMaskHelper.LOUPE_GRID_SIZE
                val cell = size.width / n.toFloat()
                // Latar kotak catur halus untuk piksel di luar gambar
                drawRect(Color(0xFFE5E7EB))
                var idx = 0
                for (row in 0 until n) {
                    for (col in 0 until n) {
                        val argb = sample.gridArgb[idx++]
                        if (argb != 0) {
                            drawRect(
                                color = Color(argb),
                                topLeft = Offset(col * cell, row * cell),
                                size = Size(cell + 0.5f, cell + 0.5f)
                            )
                        }
                    }
                }
                // Kotak bidik piksel tengah (5, 5) — putih luar + gelap dalam (colors.js baris 131-132)
                val cx = 5f * cell
                val cy = 5f * cell
                drawRect(
                    color = Color.White,
                    topLeft = Offset(cx - 1f, cy - 1f),
                    size = Size(cell + 2f, cell + 2f),
                    style = Stroke(width = 2.5f)
                )
                drawRect(
                    color = InkoraInk,
                    topLeft = Offset(cx, cy),
                    size = Size(cell, cell),
                    style = Stroke(width = 1.5f)
                )
            }
            Spacer(Modifier.height(4.dp))
            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(5.dp),
                modifier = Modifier.padding(bottom = 2.dp)
            ) {
                Box(
                    modifier = Modifier
                        .size(12.dp)
                        .clip(CircleShape)
                        .background(Color(sample.centerArgb))
                        .border(1.dp, InkoraBorder, CircleShape)
                )
                Text(
                    text = sample.hex,
                    style = MaterialTheme.typography.bodySmall,
                    fontWeight = FontWeight.Bold,
                    color = InkoraInk
                )
            }
        }
    }
}
