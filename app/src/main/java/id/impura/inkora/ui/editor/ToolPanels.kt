package id.impura.inkora.ui.editor

import androidx.compose.foundation.BorderStroke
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
import androidx.compose.foundation.layout.PaddingValues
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
import androidx.compose.material.icons.filled.Delete
import androidx.compose.material.icons.filled.MyLocation
import androidx.compose.material.icons.filled.RotateRight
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
import id.impura.inkora.editor.PanelCornerStyle
import id.impura.inkora.editor.PanelLayer
import id.impura.inkora.editor.RepairEngineMode
import id.impura.inkora.editor.RepairMaskHelper
import id.impura.inkora.editor.RepairSelectionShape
import id.impura.inkora.editor.RepairSettings
import id.impura.inkora.editor.TextEffectLimits
import id.impura.inkora.nativebridge.RepairMethod
import id.impura.inkora.nativebridge.RepairTargetMode
import id.impura.inkora.ui.theme.InkoraBlue
import id.impura.inkora.ui.theme.InkoraBorder
import id.impura.inkora.ui.theme.InkoraDanger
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
 * (`Standar | Panel Gradasi | Smart+`, `Kuas | Kotak`, `Cat | Kloning`, `Aligned | Fixed`, `Dasar | Efek | Bentuk`).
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
 * **Toggle Chip** tegas untuk opsi on/off (`Jaga Bingkai`, `Auto Ink`, `Auto Ink Lokal`, `Kunci Warna`, `Gabungkan`, dll.).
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
 * Bar cepat untuk alat **Pulihkan** (Engine V2: `Standar | Panel Gradasi | Smart+`,
 * `Jaga Bingkai`, `Auto Ink Lokal`, `Kunci Warna`, morfologi `-1/+1/+2`, arah inpaint, & `+ Panel`).
 */
@Composable
fun RepairQuickBar(
    settings: RepairSettings,
    hasPendingMask: Boolean,
    hasLastRepair: Boolean,
    autoInkPickMode: Boolean,
    onSettingsChange: (RepairSettings) -> Unit,
    onToggleAutoInkPick: () -> Unit,
    onRunAdaptiveAutoInk: () -> Unit,
    onRunOutlinedTextMask: () -> Unit,
    onOpenColorKeyColorPicker: () -> Unit,
    onPickColorKeyEyedropper: () -> Unit,
    onRunColorKeyMask: () -> Unit,
    onMorphMask: (Int) -> Unit,
    onAddRebuildPanel: () -> Unit,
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
        // Baris 1: Mode Mesin V2 (+ AI LaMa) + Alat Seleksi + Jaga Bingkai + Detektor Masker
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .horizontalScroll(rememberScrollState()),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(8.dp)
        ) {
            InkoraSegmentedControl(
                options = listOf(
                    SegmentedOption(RepairEngineMode.STANDARD, "Standar"),
                    SegmentedOption(RepairEngineMode.GRADIENT_PANEL, "Panel Gradasi"),
                    SegmentedOption(RepairEngineMode.SMART_PLUS, "Smart+"),
                    SegmentedOption(RepairEngineMode.AI_LAMA, "AI LaMa")
                ),
                selected = settings.engineMode,
                onSelect = { nextMode ->
                    onSettingsChange(
                        settings.copy(
                            engineMode = nextMode,
                            protectFrame = if (nextMode == RepairEngineMode.GRADIENT_PANEL) true else settings.protectFrame,
                            directionPickMode = if (nextMode != RepairEngineMode.SMART_PLUS) false else settings.directionPickMode
                        )
                    )
                }
            )
            InkoraToggleChip(
                label = "Jaga Bingkai",
                checked = settings.protectFrame,
                onClick = { onSettingsChange(settings.copy(protectFrame = !settings.protectFrame)) }
            )
            InkoraSegmentedControl(
                options = listOf(
                    SegmentedOption(RepairSelectionShape.BRUSH, "Kuas", Icons.Default.Brush),
                    SegmentedOption(RepairSelectionShape.RECT, "Kotak", Icons.Default.CropFree)
                ),
                selected = if (autoInkPickMode || settings.directionPickMode) null else settings.shape,
                onSelect = { shape ->
                    if (shape != null) {
                        if (autoInkPickMode) onToggleAutoInkPick()
                        onSettingsChange(settings.copy(shape = shape, directionPickMode = false))
                    }
                }
            )
            InkoraToggleChip(
                label = "Auto Ink",
                checked = autoInkPickMode,
                icon = Icons.Default.AutoFixNormal,
                onClick = {
                    if (!autoInkPickMode && settings.directionPickMode) {
                        onSettingsChange(settings.copy(directionPickMode = false))
                    }
                    onToggleAutoInkPick()
                }
            )
            InkoraToggleChip(
                label = "Auto Ink Lokal",
                checked = settings.adaptiveAutoInk,
                icon = Icons.Default.AutoFixNormal,
                onClick = {
                    val next = !settings.adaptiveAutoInk
                    onSettingsChange(
                        settings.copy(
                            adaptiveAutoInk = next,
                            outlinedTextMode = if (next) false else settings.outlinedTextMode,
                            colorKeyMode = if (next) false else settings.colorKeyMode,
                            shape = if (next) RepairSelectionShape.RECT else settings.shape,
                            directionPickMode = false
                        )
                    )
                    if (next && hasPendingMask) {
                        onRunAdaptiveAutoInk()
                    }
                }
            )
            InkoraToggleChip(
                label = "Teks Outline",
                checked = settings.outlinedTextMode,
                icon = Icons.Default.AutoFixNormal,
                onClick = {
                    val next = !settings.outlinedTextMode
                    onSettingsChange(
                        settings.copy(
                            outlinedTextMode = next,
                            adaptiveAutoInk = if (next) false else settings.adaptiveAutoInk,
                            colorKeyMode = if (next) false else settings.colorKeyMode,
                            shape = if (next) RepairSelectionShape.RECT else settings.shape,
                            directionPickMode = false
                        )
                    )
                    if (next && hasPendingMask) {
                        onRunOutlinedTextMask()
                    }
                }
            )
            InkoraToggleChip(
                label = "Kunci Warna",
                checked = settings.colorKeyMode,
                icon = Icons.Default.Colorize,
                onClick = {
                    val next = !settings.colorKeyMode
                    onSettingsChange(
                        settings.copy(
                            colorKeyMode = next,
                            adaptiveAutoInk = if (next) false else settings.adaptiveAutoInk,
                            outlinedTextMode = if (next) false else settings.outlinedTextMode,
                            shape = if (next) RepairSelectionShape.RECT else settings.shape,
                            directionPickMode = false
                        )
                    )
                }
            )
            InkoraToggleChip(
                label = "Gabungkan",
                checked = settings.combineStrokes,
                onClick = { onSettingsChange(settings.copy(combineStrokes = !settings.combineStrokes)) }
            )
            AssistChip(
                onClick = onAddRebuildPanel,
                label = { Text("+ Panel Sistem") }
            )
            AssistChip(
                onClick = onOpenOptions,
                leadingIcon = { Icon(Icons.Default.Tune, contentDescription = null, modifier = Modifier.size(16.dp)) },
                label = { Text("Opsi") }
            )
        }

        // Baris kontekstual Smart+ (Radius Cari & Garis Arah)
        if (settings.engineMode == RepairEngineMode.SMART_PLUS) {
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .horizontalScroll(rememberScrollState()),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                val dir = settings.directionLine
                val dirLabel = if (dir != null) "Arah (${dir.angleDeg.roundToInt()}°)" else "Tarik Arah"
                InkoraToggleChip(
                    label = dirLabel,
                    checked = settings.directionPickMode || dir != null,
                    onClick = {
                        if (autoInkPickMode) onToggleAutoInkPick()
                        onSettingsChange(settings.copy(directionPickMode = !settings.directionPickMode))
                    }
                )
                if (dir != null) {
                    Surface(
                        shape = CircleShape,
                        color = Color.White,
                        border = BorderStroke(1.dp, InkoraBorder),
                        modifier = Modifier
                            .size(26.dp)
                            .clip(CircleShape)
                            .clickable {
                                onSettingsChange(settings.copy(directionLine = null, directionPickMode = false))
                            }
                    ) {
                        Box(contentAlignment = Alignment.Center) {
                            Icon(Icons.Default.Close, contentDescription = "Hapus arah", modifier = Modifier.size(14.dp), tint = InkoraInk)
                        }
                    }
                }
                Text(
                    text = "Radius Cari: ${settings.searchRadius}px",
                    style = MaterialTheme.typography.labelMedium,
                    color = InkoraInk
                )
                Slider(
                    value = settings.searchRadius.toFloat(),
                    onValueChange = {
                        onSettingsChange(settings.copy(searchRadius = TextEffectLimits.clampSearchRadius(it.roundToInt())))
                    },
                    valueRange = 24f..96f,
                    modifier = Modifier.width(120.dp)
                )
            }
        }

        // Baris kontekstual Kunci Warna (sampel warna huruf + Pipet + Toleransi + Tandai)
        if (settings.colorKeyMode) {
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .horizontalScroll(rememberScrollState()),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                Row(
                    modifier = Modifier
                        .clip(RoundedCornerShape(18.dp))
                        .border(1.dp, InkoraBorder, RoundedCornerShape(18.dp))
                        .background(Color.White)
                        .clickable(onClick = onOpenColorKeyColorPicker)
                        .padding(horizontal = 10.dp, vertical = 6.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(6.dp)
                ) {
                    Box(
                        modifier = Modifier
                            .size(16.dp)
                            .clip(CircleShape)
                            .background(Color(settings.colorKeyArgb))
                            .border(1.dp, InkoraBorder, CircleShape)
                    )
                    Text(argbToHex(settings.colorKeyArgb), style = MaterialTheme.typography.bodySmall)
                }
                AssistChip(
                    onClick = onPickColorKeyEyedropper,
                    leadingIcon = { Icon(Icons.Default.Colorize, contentDescription = null, modifier = Modifier.size(16.dp)) },
                    label = { Text("Pipet Huruf") }
                )
                Text(
                    "Tol ${(settings.colorKeyTolerance * 100).roundToInt()}%",
                    style = MaterialTheme.typography.labelMedium,
                    color = InkoraInk
                )
                Slider(
                    value = settings.colorKeyTolerance,
                    onValueChange = {
                        onSettingsChange(settings.copy(colorKeyTolerance = TextEffectLimits.clampColorKeyTolerance(it)))
                    },
                    valueRange = 0.05f..0.60f,
                    modifier = Modifier.width(100.dp)
                )
                Button(
                    onClick = onRunColorKeyMask,
                    contentPadding = PaddingValues(horizontal = 12.dp, vertical = 6.dp)
                ) {
                    Text("Tandai", style = MaterialTheme.typography.labelMedium)
                }
            }
        }

        // Baris Aksi Masker: Morfologi cepat (-1 / +1 / +2 px) + Hapus + Terapkan
        if (hasPendingMask) {
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .horizontalScroll(rememberScrollState()),
                horizontalArrangement = Arrangement.spacedBy(6.dp),
                verticalAlignment = Alignment.CenterVertically
            ) {
                Text("Mask:", style = MaterialTheme.typography.labelSmall, color = InkoraMuted)
                listOf(-1 to "-1px", 1 to "+1px", 2 to "+2px").forEach { (step, lbl) ->
                    Surface(
                        shape = RoundedCornerShape(14.dp),
                        color = Color.White,
                        border = BorderStroke(1.dp, Color(0xFFCBD5E1)),
                        modifier = Modifier
                            .clip(RoundedCornerShape(14.dp))
                            .clickable { onMorphMask(step) }
                    ) {
                        Text(
                            text = lbl,
                            style = MaterialTheme.typography.labelMedium,
                            fontWeight = FontWeight.Bold,
                            color = InkoraInk,
                            modifier = Modifier.padding(horizontal = 10.dp, vertical = 6.dp)
                        )
                    }
                }
                if (settings.adaptiveAutoInk) {
                    OutlinedButton(
                        onClick = onRunAdaptiveAutoInk,
                        contentPadding = PaddingValues(horizontal = 10.dp, vertical = 6.dp)
                    ) {
                        Text("Deteksi Lokal", style = MaterialTheme.typography.labelMedium)
                    }
                }
                OutlinedButton(
                    onClick = onClearMask,
                    contentPadding = PaddingValues(horizontal = 10.dp, vertical = 6.dp)
                ) {
                    Text("Hapus", style = MaterialTheme.typography.labelMedium)
                }
                Button(
                    onClick = onApplyRepair,
                    contentPadding = PaddingValues(horizontal = 14.dp, vertical = 6.dp)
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
 * Sheet pengaturan lengkap Smart Repair (`Pulihkan` V2).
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
            Text("Opsi Pemulihan (Pulihkan V2)", style = MaterialTheme.typography.titleMedium)

            Text("Mesin Pemulihan", style = MaterialTheme.typography.labelLarge)
            InkoraSegmentedControl(
                options = listOf(
                    SegmentedOption(RepairEngineMode.STANDARD, "Standar"),
                    SegmentedOption(RepairEngineMode.GRADIENT_PANEL, "Panel Gradasi"),
                    SegmentedOption(RepairEngineMode.SMART_PLUS, "Smart+")
                ),
                selected = settings.engineMode,
                onSelect = { nextMode ->
                    onSettingsChange(
                        settings.copy(
                            engineMode = nextMode,
                            protectFrame = if (nextMode == RepairEngineMode.GRADIENT_PANEL) true else settings.protectFrame
                        )
                    )
                }
            )

            Row(
                modifier = Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.SpaceBetween
            ) {
                Column(modifier = Modifier.weight(1f)) {
                    Text("Jaga Bingkai (Protect Frame)", style = MaterialTheme.typography.bodyMedium)
                    Text(
                        "Lindungi garis border lurus & sudut bevel 45° panel sistem",
                        style = MaterialTheme.typography.bodySmall,
                        color = InkoraMuted
                    )
                }
                Switch(
                    checked = settings.protectFrame,
                    onCheckedChange = { onSettingsChange(settings.copy(protectFrame = it)) }
                )
            }

            if (settings.engineMode == RepairEngineMode.SMART_PLUS) {
                HorizontalDivider(color = InkoraBorder)
                Text("Pengaturan Smart+ (Multi-Skala & Arah)", style = MaterialTheme.typography.labelLarge)
                Text("Radius pencarian lokal: ${settings.searchRadius} px", style = MaterialTheme.typography.bodySmall)
                Slider(
                    value = settings.searchRadius.toFloat(),
                    onValueChange = {
                        onSettingsChange(settings.copy(searchRadius = TextEffectLimits.clampSearchRadius(it.roundToInt())))
                    },
                    valueRange = 24f..96f
                )
                Text("Blending tepi halus (feather): ${settings.featherPx} px", style = MaterialTheme.typography.bodySmall)
                Slider(
                    value = settings.featherPx.toFloat(),
                    onValueChange = { onSettingsChange(settings.copy(featherPx = it.roundToInt().coerceIn(0, 6))) },
                    valueRange = 0f..6f,
                    steps = 5
                )
            }

            if (settings.engineMode == RepairEngineMode.STANDARD) {
                Text("Metode Pemulihan Standar", style = MaterialTheme.typography.labelLarge)
                FlowRow(horizontalArrangement = Arrangement.spacedBy(6.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                    RepairMethod.entries.forEach { method ->
                        FilterChip(
                            selected = settings.method == method,
                            onClick = { onSettingsChange(settings.copy(method = method)) },
                            label = { Text(repairMethodLabel(method)) }
                        )
                    }
                }
            }

            if (settings.colorKeyMode) {
                HorizontalDivider(color = InkoraBorder)
                Text("Kunci Warna (Color-Keyed Removal)", style = MaterialTheme.typography.labelLarge)
                Text(
                    "Toleransi warna OKLab: ${(settings.colorKeyTolerance * 100).roundToInt()}%",
                    style = MaterialTheme.typography.bodySmall
                )
                Slider(
                    value = settings.colorKeyTolerance,
                    onValueChange = {
                        onSettingsChange(settings.copy(colorKeyTolerance = TextEffectLimits.clampColorKeyTolerance(it)))
                    },
                    valueRange = 0.05f..0.60f
                )
                Text("Feather tepi huruf: ${settings.colorKeyFeather} px", style = MaterialTheme.typography.bodySmall)
                Slider(
                    value = settings.colorKeyFeather.toFloat(),
                    onValueChange = { onSettingsChange(settings.copy(colorKeyFeather = it.roundToInt().coerceIn(0, 2))) },
                    valueRange = 0f..2f,
                    steps = 1
                )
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

            if (settings.engineMode != RepairEngineMode.GRADIENT_PANEL) {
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
            }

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
 * Bar cepat untuk alat **Kuas** (Cat Solid & Kloning V2: `Aligned | Fixed`, `Flip H/V`, `Putar 90°`, `Feather`).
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
            InkoraSegmentedControl(
                options = listOf(
                    SegmentedOption(true, "Aligned"),
                    SegmentedOption(false, "Fixed")
                ),
                selected = settings.cloneAligned,
                onSelect = { onSettingsChange(settings.copy(cloneAligned = it)) }
            )
            InkoraToggleChip(
                label = "Flip H",
                checked = settings.cloneFlipH,
                onClick = { onSettingsChange(settings.copy(cloneFlipH = !settings.cloneFlipH)) }
            )
            InkoraToggleChip(
                label = "Flip V",
                checked = settings.cloneFlipV,
                onClick = { onSettingsChange(settings.copy(cloneFlipV = !settings.cloneFlipV)) }
            )
            InkoraToggleChip(
                label = "${settings.cloneRotationDeg}°",
                checked = settings.cloneRotationDeg != 0,
                icon = Icons.Default.RotateRight,
                onClick = {
                    val nextRot = TextEffectLimits.normalizeRotation90(settings.cloneRotationDeg + 90)
                    onSettingsChange(settings.copy(cloneRotationDeg = nextRot))
                }
            )
        }

        AssistChip(
            onClick = onOpenOptions,
            leadingIcon = { Icon(Icons.Default.Tune, contentDescription = null, modifier = Modifier.size(16.dp)) },
            label = {
                Text(
                    if (settings.mode == BrushMode.CLONE) "${settings.size}px • F${settings.feather}%"
                    else "${settings.size}px"
                )
            }
        )
    }
}

@OptIn(ExperimentalMaterial3Api::class, ExperimentalLayoutApi::class)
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
                .verticalScroll(rememberScrollState())
                .padding(horizontal = 20.dp, vertical = 8.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp)
        ) {
            Text(
                if (settings.mode == BrushMode.PAINT) "Opsi Kuas Cat" else "Opsi Kuas Kloning (Clone Stamp V2)",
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
            } else {
                Text("Kelembutan tepi (Feather): ${settings.feather}%", style = MaterialTheme.typography.bodySmall)
                Slider(
                    value = settings.feather.toFloat(),
                    onValueChange = {
                        onSettingsChange(settings.copy(feather = TextEffectLimits.clampFeatherPct(it.roundToInt())))
                    },
                    valueRange = 0f..100f
                )

                Text("Mode Penjejakan Sumber", style = MaterialTheme.typography.labelLarge)
                InkoraSegmentedControl(
                    options = listOf(
                        SegmentedOption(true, "Aligned (Ikuti Sapuan)"),
                        SegmentedOption(false, "Fixed (Ulang dari Sumber)")
                    ),
                    selected = settings.cloneAligned,
                    onSelect = { onSettingsChange(settings.copy(cloneAligned = it)) }
                )

                Text("Transformasi Sumber", style = MaterialTheme.typography.labelLarge)
                FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    InkoraToggleChip(
                        label = "Flip Horizontal",
                        checked = settings.cloneFlipH,
                        onClick = { onSettingsChange(settings.copy(cloneFlipH = !settings.cloneFlipH)) }
                    )
                    InkoraToggleChip(
                        label = "Flip Vertikal",
                        checked = settings.cloneFlipV,
                        onClick = { onSettingsChange(settings.copy(cloneFlipV = !settings.cloneFlipV)) }
                    )
                    listOf(0, 90, 180, 270).forEach { deg ->
                        FilterChip(
                            selected = settings.cloneRotationDeg == deg,
                            onClick = { onSettingsChange(settings.copy(cloneRotationDeg = deg)) },
                            label = { Text("Putar $deg°") }
                        )
                    }
                }
            }
            Spacer(Modifier.height(12.dp))
        }
    }
}

/**
 * Sheet properti untuk **`Rebuild Panel Sistem`** ([PanelLayer]).
 */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun PanelPropertiesSheet(
    panel: PanelLayer,
    maxPageW: Int,
    maxPageH: Int,
    onUpdate: (PanelLayer, coalesceKey: String?) -> Unit,
    onSampleFromBackdrop: () -> Unit,
    onPickTopColor: () -> Unit,
    onPickBottomColor: () -> Unit,
    onPickBorderColor: () -> Unit,
    onPickGlowColor: () -> Unit,
    onDelete: () -> Unit,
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
            Row(
                modifier = Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.SpaceBetween
            ) {
                Text("Properti Panel Sistem", style = MaterialTheme.typography.titleMedium)
                IconButton(onClick = onDelete) {
                    Icon(Icons.Default.Delete, contentDescription = "Hapus panel", tint = InkoraDanger)
                }
            }

            Text("Bentuk Sudut Panel", style = MaterialTheme.typography.labelLarge)
            InkoraSegmentedControl(
                options = PanelCornerStyle.entries.map { SegmentedOption(it, it.labelId) },
                selected = panel.cornerStyle,
                onSelect = { onUpdate(panel.copy(cornerStyle = it), null) }
            )
            if (panel.cornerStyle != PanelCornerStyle.RECT) {
                val lbl = if (panel.cornerStyle == PanelCornerStyle.BEVEL_45) "Potongan Bevel 45°" else "Radius Sudut"
                Text("$lbl: ${panel.cornerRadius.roundToInt()} px", style = MaterialTheme.typography.bodySmall)
                Slider(
                    value = panel.cornerRadius,
                    onValueChange = { onUpdate(panel.copy(cornerRadius = it), "panel_rad_${panel.id}") },
                    valueRange = 2f..90f
                )
            }

            Text(
                "Ukuran: ${panel.w.roundToInt()} × ${panel.h.roundToInt()} px",
                style = MaterialTheme.typography.bodySmall
            )
            Slider(
                value = panel.w.toFloat(),
                onValueChange = { onUpdate(panel.copy(w = it.toDouble()), "panel_w_${panel.id}") },
                valueRange = 40f..maxPageW.coerceAtLeast(100).toFloat()
            )
            Slider(
                value = panel.h.toFloat(),
                onValueChange = { onUpdate(panel.copy(h = it.toDouble()), "panel_h_${panel.id}") },
                valueRange = 32f..maxPageH.coerceAtLeast(100).toFloat()
            )

            HorizontalDivider(color = InkoraBorder)

            Row(
                modifier = Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.SpaceBetween
            ) {
                Text("Kaca Gradasi Transparan", style = MaterialTheme.typography.labelLarge)
                OutlinedButton(
                    onClick = onSampleFromBackdrop,
                    contentPadding = PaddingValues(horizontal = 10.dp, vertical = 4.dp)
                ) {
                    Text("Ambil dari Latar", style = MaterialTheme.typography.labelSmall)
                }
            }
            Row(horizontalArrangement = Arrangement.spacedBy(10.dp), verticalAlignment = Alignment.CenterVertically) {
                PanelColorPill("Atas", panel.colorTopArgb, onPickTopColor)
                PanelColorPill("Bawah", panel.colorBottomArgb, onPickBottomColor)
            }
            Text("Opasitas kaca: ${panel.glassOpacity}%  •  Sudut: ${panel.gradientAngle.roundToInt()}°", style = MaterialTheme.typography.bodySmall)
            Slider(
                value = panel.glassOpacity.toFloat(),
                onValueChange = { onUpdate(panel.copy(glassOpacity = it.roundToInt()), "panel_op_${panel.id}") },
                valueRange = 0f..100f
            )
            Slider(
                value = panel.gradientAngle,
                onValueChange = { onUpdate(panel.copy(gradientAngle = it), "panel_ang_${panel.id}") },
                valueRange = 0f..360f
            )

            HorizontalDivider(color = InkoraBorder)

            Text("Bingkai & Neon Outer Glow", style = MaterialTheme.typography.labelLarge)
            Row(horizontalArrangement = Arrangement.spacedBy(10.dp), verticalAlignment = Alignment.CenterVertically) {
                PanelColorPill("Bingkai", panel.borderColorArgb, onPickBorderColor)
                PanelColorPill("Glow", panel.glowColorArgb, onPickGlowColor)
            }
            Text("Tebal bingkai: ${String.format("%.1f", panel.borderWidth)} px", style = MaterialTheme.typography.bodySmall)
            Slider(
                value = panel.borderWidth,
                onValueChange = { onUpdate(panel.copy(borderWidth = it), "panel_bw_${panel.id}") },
                valueRange = 0f..16f
            )
            Text("Radius glow: ${panel.glowRadius.roundToInt()} px  •  Opasitas glow: ${panel.glowOpacity}%", style = MaterialTheme.typography.bodySmall)
            Slider(
                value = panel.glowRadius,
                onValueChange = { onUpdate(panel.copy(glowRadius = it), "panel_gr_${panel.id}") },
                valueRange = 0f..48f
            )
            Slider(
                value = panel.glowOpacity.toFloat(),
                onValueChange = { onUpdate(panel.copy(glowOpacity = it.roundToInt()), "panel_go_${panel.id}") },
                valueRange = 0f..100f
            )

            HorizontalDivider(color = InkoraBorder)

            Row(
                modifier = Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.SpaceBetween
            ) {
                Text(" Tekstur Scanline Horizontal", style = MaterialTheme.typography.labelLarge)
                Switch(
                    checked = panel.scanlineEnabled,
                    onCheckedChange = { onUpdate(panel.copy(scanlineEnabled = it), null) }
                )
            }
            if (panel.scanlineEnabled) {
                Text(
                    "Jarak garis: ${panel.scanlineSpacing} px  •  Opasitas: ${panel.scanlineOpacity}%",
                    style = MaterialTheme.typography.bodySmall
                )
                Slider(
                    value = panel.scanlineSpacing.toFloat(),
                    onValueChange = { onUpdate(panel.copy(scanlineSpacing = it.roundToInt().coerceIn(2, 32)), "panel_ss_${panel.id}") },
                    valueRange = 2f..24f
                )
                Slider(
                    value = panel.scanlineOpacity.toFloat(),
                    onValueChange = { onUpdate(panel.copy(scanlineOpacity = it.roundToInt().coerceIn(0, 80)), "panel_so_${panel.id}") },
                    valueRange = 0f..60f
                )
            }
            Spacer(Modifier.height(14.dp))
        }
    }
}

@Composable
private fun PanelColorPill(label: String, argb: Int, onClick: () -> Unit) {
    Row(
        modifier = Modifier
            .clip(RoundedCornerShape(20.dp))
            .border(1.dp, InkoraBorder, RoundedCornerShape(20.dp))
            .background(Color.White)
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
