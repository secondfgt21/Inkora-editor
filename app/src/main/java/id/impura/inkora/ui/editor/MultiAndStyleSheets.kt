package id.impura.inkora.ui.editor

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
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.AddPhotoAlternate
import androidx.compose.material.icons.filled.ArrowDownward
import androidx.compose.material.icons.filled.ArrowUpward
import androidx.compose.material.icons.filled.AutoAwesome
import androidx.compose.material.icons.filled.CleaningServices
import androidx.compose.material.icons.filled.ContentCopy
import androidx.compose.material.icons.filled.Delete
import androidx.compose.material.icons.filled.FileDownload
import androidx.compose.material.icons.filled.FileUpload
import androidx.compose.material.icons.filled.FormatListNumbered
import androidx.compose.material.icons.filled.PlayArrow
import androidx.compose.material.icons.filled.RestartAlt
import androidx.compose.material.icons.filled.Science
import androidx.compose.material.icons.filled.Star
import androidx.compose.material.icons.filled.StarOutline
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
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Slider
import androidx.compose.material3.Surface
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import id.impura.inkora.editor.BubbleStyleData
import id.impura.inkora.editor.BubbleStyleEntry
import id.impura.inkora.editor.BubbleStyleStore
import id.impura.inkora.editor.ManualPendingScript
import id.impura.inkora.editor.MultiPickMode
import id.impura.inkora.editor.MultiSettings
import id.impura.inkora.editor.PageSummaryItem
import id.impura.inkora.editor.QueuedRegion
import id.impura.inkora.editor.ScriptEntry
import id.impura.inkora.editor.ScriptEntryKind
import id.impura.inkora.editor.ScriptFormat
import id.impura.inkora.editor.ScriptParser
import id.impura.inkora.editor.ScriptQueueState
import id.impura.inkora.editor.TextLayer
import id.impura.inkora.nativebridge.BubbleKind
import id.impura.inkora.ui.theme.InkoraBlue
import id.impura.inkora.ui.theme.InkoraBorder
import id.impura.inkora.ui.theme.InkoraDanger
import id.impura.inkora.ui.theme.InkoraInk
import id.impura.inkora.ui.theme.InkoraMuted
import id.impura.inkora.ui.theme.InkoraShade
import id.impura.inkora.ui.theme.InkoraTint
import kotlin.math.roundToInt

/**
 * Bar cepat untuk alat **Multi balon** (`Ketuk`, `Area`, `Pindai` + `LTR`/`RTL` + aksi batch).
 */
@Composable
fun MultiQuickBar(
    settings: MultiSettings,
    queueCount: Int,
    remainingScriptCount: Int,
    onSettingsChange: (MultiSettings) -> Unit,
    onOpenQueueSheet: () -> Unit,
    onRunCleanOnly: () -> Unit,
    onRunFillScript: () -> Unit,
    onReflowPage: () -> Unit
) {
    Column(
        modifier = Modifier
            .fillMaxWidth()
            .background(InkoraShade)
            .padding(horizontal = 10.dp, vertical = 4.dp),
        verticalArrangement = Arrangement.spacedBy(4.dp)
    ) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .horizontalScroll(rememberScrollState()),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(8.dp)
        ) {
            InkoraSegmentedControl(
                options = MultiPickMode.entries.map { SegmentedOption(it, it.labelId) },
                selected = settings.pickMode,
                onSelect = { onSettingsChange(settings.copy(pickMode = it)) }
            )
            if (settings.pickMode == MultiPickMode.SCAN) {
                InkoraToggleChip(
                    label = if (settings.rtl) "RTL (←)" else "LTR (→)",
                    checked = settings.rtl,
                    onClick = { onSettingsChange(settings.copy(rtl = !settings.rtl)) }
                )
            }
            AssistChip(
                onClick = onOpenQueueSheet,
                leadingIcon = { Icon(Icons.Default.FormatListNumbered, contentDescription = null, modifier = Modifier.size(16.dp)) },
                label = { Text("Antrean ($queueCount)") }
            )
            AssistChip(
                onClick = onReflowPage,
                leadingIcon = { Icon(Icons.Default.AutoAwesome, contentDescription = null, modifier = Modifier.size(16.dp)) },
                label = { Text("Rapikan") }
            )
        }

        if (queueCount > 0) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                OutlinedButton(
                    onClick = onRunCleanOnly,
                    modifier = Modifier.weight(1f)
                ) {
                    Icon(Icons.Default.CleaningServices, contentDescription = null, modifier = Modifier.size(16.dp))
                    Spacer(Modifier.width(4.dp))
                    Text("Bersihkan ($queueCount)")
                }
                Button(
                    onClick = onRunFillScript,
                    modifier = Modifier.weight(1f)
                ) {
                    Icon(Icons.Default.PlayArrow, contentDescription = null, modifier = Modifier.size(16.dp))
                    Spacer(Modifier.width(4.dp))
                    Text("Isi Naskah ($remainingScriptCount)")
                }
            }
        }
    }
}

/**
 * Sheet manajemen antrean **Multi balon** (urutkan, ganti jenis, hapus, opsi batch & toleransi).
 */
@OptIn(ExperimentalMaterial3Api::class, ExperimentalLayoutApi::class)
@Composable
fun MultiQueueSheet(
    queue: List<QueuedRegion>,
    scriptRemaining: List<String>,
    settings: MultiSettings,
    onSettingsChange: (MultiSettings) -> Unit,
    onResortReadingOrder: (Boolean) -> Unit,
    onMoveUp: (Int) -> Unit,
    onRemove: (Int) -> Unit,
    onChangeKind: (Int, BubbleKind) -> Unit,
    onClearQueue: () -> Unit,
    onReflowPage: () -> Unit,
    onRunCleanOnly: () -> Unit,
    onRunFillScript: () -> Unit,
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
                Text("Antrean Multi Balon (${queue.size})", style = MaterialTheme.typography.titleMedium)
                if (queue.isNotEmpty()) {
                    TextButton(onClick = onClearQueue) { Text("Kosongkan", color = InkoraDanger) }
                }
            }

            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                FilterChip(
                    selected = !settings.rtl,
                    onClick = { onResortReadingOrder(false) },
                    label = { Text("Urutkan LTR (→)") }
                )
                FilterChip(
                    selected = settings.rtl,
                    onClick = { onResortReadingOrder(true) },
                    label = { Text("Urutkan RTL (←)") }
                )
            }

            if (queue.isEmpty()) {
                Text(
                    "Belum ada region di antrean. Gunakan mode Ketuk, Area, atau Pindai di kanvas.",
                    style = MaterialTheme.typography.bodySmall,
                    color = InkoraMuted
                )
            } else {
                queue.forEachIndexed { idx, reg ->
                    Surface(
                        shape = RoundedCornerShape(10.dp),
                        color = InkoraShade,
                        modifier = Modifier.fillMaxWidth()
                    ) {
                        Column(
                            modifier = Modifier.padding(10.dp),
                            verticalArrangement = Arrangement.spacedBy(4.dp)
                        ) {
                            Row(
                                modifier = Modifier.fillMaxWidth(),
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.SpaceBetween
                            ) {
                                Text(
                                    "#${idx + 1} • ${BubbleStyleStore.kindLabelIndonesian(reg.kind)}" +
                                        if (reg.manual) " (Area)" else "",
                                    style = MaterialTheme.typography.labelLarge
                                )
                                Row {
                                    IconButton(
                                        enabled = idx > 0,
                                        onClick = { onMoveUp(idx) },
                                        modifier = Modifier.size(30.dp)
                                    ) {
                                        Icon(Icons.Default.ArrowUpward, contentDescription = "Naikkan", modifier = Modifier.size(16.dp))
                                    }
                                    IconButton(
                                        onClick = { onRemove(idx) },
                                        modifier = Modifier.size(30.dp)
                                    ) {
                                        Icon(Icons.Default.Delete, contentDescription = "Hapus", tint = InkoraDanger, modifier = Modifier.size(16.dp))
                                    }
                                }
                            }
                            Text(
                                text = scriptRemaining.getOrNull(idx) ?: "(Belum ada baris naskah)",
                                style = MaterialTheme.typography.bodySmall,
                                color = InkoraMuted,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis
                            )
                            Row(
                                modifier = Modifier.horizontalScroll(rememberScrollState()),
                                horizontalArrangement = Arrangement.spacedBy(4.dp)
                            ) {
                                BubbleKind.entries.forEach { k ->
                                    FilterChip(
                                        selected = reg.kind == k,
                                        onClick = { onChangeKind(idx, k) },
                                        label = { Text(BubbleStyleStore.kindLabelIndonesian(k)) }
                                    )
                                }
                            }
                        }
                    }
                }
            }

            HorizontalDivider(color = InkoraBorder)

            // Pengaturan saat mengisi
            Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.SpaceBetween) {
                Text("Bersihkan balon saat diisi", style = MaterialTheme.typography.bodyMedium)
                Switch(checked = settings.autoClean, onCheckedChange = { onSettingsChange(settings.copy(autoClean = it)) })
            }
            Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.SpaceBetween) {
                Text("Sesuaikan ukuran teks (Typeset)", style = MaterialTheme.typography.bodyMedium)
                Switch(checked = settings.autoFit, onCheckedChange = { onSettingsChange(settings.copy(autoFit = it)) })
            }
            Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.SpaceBetween) {
                Text("Pakai Gaya Utama per jenis", style = MaterialTheme.typography.bodyMedium)
                Switch(checked = settings.autoStyles, onCheckedChange = { onSettingsChange(settings.copy(autoStyles = it)) })
            }

            Text("Toleransi warna deteksi: ${settings.tolerance}", style = MaterialTheme.typography.bodySmall)
            Slider(
                value = settings.tolerance.toFloat(),
                onValueChange = { onSettingsChange(settings.copy(tolerance = it.roundToInt())) },
                valueRange = 4f..98f
            )

            OutlinedButton(
                onClick = {
                    onDismiss()
                    onReflowPage()
                },
                modifier = Modifier.fillMaxWidth()
            ) {
                Icon(Icons.Default.AutoAwesome, contentDescription = null, modifier = Modifier.size(18.dp))
                Spacer(Modifier.width(6.dp))
                Text("Rapikan semua balon di halaman ini")
            }

            if (queue.isNotEmpty()) {
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    OutlinedButton(
                        onClick = {
                            onDismiss()
                            onRunCleanOnly()
                        },
                        modifier = Modifier.weight(1f)
                    ) {
                        Text("Bersihkan Saja")
                    }
                    Button(
                        onClick = {
                            onDismiss()
                            onRunFillScript()
                        },
                        modifier = Modifier.weight(1f)
                    ) {
                        Text("Isi Naskah")
                    }
                }
            }
            Spacer(Modifier.height(12.dp))
        }
    }
}

/**
 * Sheet **Naskah** (impor `.txt`/`.tsv`/`.srt`, tempel teks, antrean baris, geser/hapus/reset).
 */
@OptIn(ExperimentalMaterial3Api::class, ExperimentalLayoutApi::class)
@Composable
fun ScriptSheet(
    queueState: ScriptQueueState,
    manualPending: List<ManualPendingScript>,
    autoFillCleanToo: Boolean,
    matchSmallToRemaining: Boolean,
    onToggleAutoFillCleanToo: () -> Unit,
    onToggleMatchSmallToRemaining: () -> Unit,
    onAutoFill: () -> Unit,
    onPlaceManualPending: (ManualPendingScript) -> Unit,
    onDismissManualPending: (String) -> Unit,
    onUpdateQueue: (ScriptQueueState) -> Unit,
    onImportScriptFile: () -> Unit,
    onDismiss: () -> Unit
) {
    var pasteInput by remember { mutableStateOf("") }
    var selectedFormat by remember { mutableStateOf(ScriptFormat.TXT) }
    val entries = queueState.entries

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
                Column {
                    Text("Naskah Dialog", style = MaterialTheme.typography.titleMedium)
                    Text(
                        "Tersisa ${queueState.remainingCount} dari ${entries.size} baris (aktif #${queueState.safeIndex + 1})",
                        style = MaterialTheme.typography.bodySmall,
                        color = InkoraMuted
                    )
                }
                OutlinedButton(onClick = onImportScriptFile) {
                    Icon(Icons.Default.FileUpload, contentDescription = null, modifier = Modifier.size(16.dp))
                    Spacer(Modifier.width(4.dp))
                    Text("Impor")
                }
            }

            // Legenda ringkas 5 aturan penandaan naskah
            Surface(color = InkoraShade, shape = RoundedCornerShape(10.dp), modifier = Modifier.fillMaxWidth()) {
                Column(modifier = Modifier.padding(horizontal = 10.dp, vertical = 8.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                    Text("Penandaan otomatis (simbol dihapus saat masuk kanvas):", style = MaterialTheme.typography.labelMedium, color = InkoraInk)
                    Text(
                        "- Balon  •  [ Kotak  •  // Sambung  •  < Luar  •  ** Kecil",
                        style = MaterialTheme.typography.bodySmall,
                        color = InkoraMuted
                    )
                }
            }

            // Kontrol Auto Isi langsung dari sheet Naskah
            if (queueState.remainingCount > 0) {
                Surface(color = InkoraTint, shape = RoundedCornerShape(12.dp), modifier = Modifier.fillMaxWidth()) {
                    Column(modifier = Modifier.padding(12.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                        Button(
                            onClick = {
                                onDismiss()
                                onAutoFill()
                            },
                            modifier = Modifier.fillMaxWidth()
                        ) {
                            Icon(Icons.Default.AutoAwesome, contentDescription = null, modifier = Modifier.size(18.dp))
                            Spacer(Modifier.width(6.dp))
                            Text("Auto Isi ke Halaman (${queueState.remainingCount} baris tersisa)")
                        }
                        FlowRow(
                            horizontalArrangement = Arrangement.spacedBy(8.dp),
                            verticalArrangement = Arrangement.spacedBy(6.dp)
                        ) {
                            InkoraToggleChip(
                                label = "Sekalian bersihkan",
                                checked = autoFillCleanToo,
                                onClick = onToggleAutoFillCleanToo
                            )
                            InkoraToggleChip(
                                label = "Cocokkan ** ke balon sisa",
                                checked = matchSmallToRemaining,
                                onClick = onToggleMatchSmallToRemaining
                            )
                        }
                    }
                }
            }

            // Daftar teks `<` / `**` yang perlu dipasang manual
            if (manualPending.isNotEmpty()) {
                HorizontalDivider(color = InkoraBorder)
                Text(
                    "Perlu dipasang manual (${manualPending.size})",
                    style = MaterialTheme.typography.labelLarge,
                    color = InkoraInk
                )
                manualPending.forEach { item ->
                    Surface(
                        shape = RoundedCornerShape(8.dp),
                        color = Color(0xFFFFF7ED),
                        modifier = Modifier
                            .fillMaxWidth()
                            .border(1.dp, Color(0xFFFED7AA), RoundedCornerShape(8.dp))
                    ) {
                        Row(
                            modifier = Modifier.padding(horizontal = 10.dp, vertical = 6.dp),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(6.dp)
                        ) {
                            ScriptEntryBadge(entry = item.entry)
                            Text(
                                text = item.entry.text,
                                style = MaterialTheme.typography.bodySmall,
                                color = InkoraInk,
                                maxLines = 2,
                                overflow = TextOverflow.Ellipsis,
                                modifier = Modifier.weight(1f)
                            )
                            TextButton(
                                onClick = {
                                    onDismiss()
                                    onPlaceManualPending(item)
                                }
                            ) {
                                Text("Pasang", fontWeight = FontWeight.Bold)
                            }
                            IconButton(
                                onClick = { onDismissManualPending(item.id) },
                                modifier = Modifier.size(26.dp)
                            ) {
                                Icon(Icons.Default.Delete, contentDescription = "Abaikan", tint = InkoraMuted, modifier = Modifier.size(15.dp))
                            }
                        }
                    }
                }
            }

            Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                ScriptFormat.entries.forEach { fmt ->
                    FilterChip(
                        selected = selectedFormat == fmt,
                        onClick = { selectedFormat = fmt },
                        label = { Text(".${fmt.extension.uppercase()}") }
                    )
                }
            }

            OutlinedTextField(
                value = pasteInput,
                onValueChange = { pasteInput = it },
                label = { Text("Tempel naskah (.txt / .tsv / .srt)") },
                minLines = 3,
                maxLines = 5,
                modifier = Modifier.fillMaxWidth()
            )
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                Button(
                    enabled = pasteInput.isNotBlank(),
                    onClick = {
                        val parsed = ScriptParser.parseToCanonicalLines(pasteInput, selectedFormat)
                        if (parsed.isNotEmpty()) {
                            onUpdateQueue(ScriptQueueState(lines = queueState.lines + parsed, activeIndex = queueState.safeIndex))
                            pasteInput = ""
                        }
                    },
                    modifier = Modifier.weight(1f)
                ) {
                    Text("Tambahkan Baris")
                }
                OutlinedButton(
                    enabled = queueState.lines.isNotEmpty(),
                    onClick = { onUpdateQueue(queueState.resetPointer()) }
                ) {
                    Icon(Icons.Default.RestartAlt, contentDescription = null, modifier = Modifier.size(16.dp))
                    Spacer(Modifier.width(4.dp))
                    Text("Dari awal")
                }
            }

            if (entries.isNotEmpty()) {
                HorizontalDivider(color = InkoraBorder)
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.SpaceBetween
                ) {
                    Text("Antrean Baris", style = MaterialTheme.typography.labelLarge)
                    TextButton(onClick = { onUpdateQueue(ScriptQueueState()) }) {
                        Text("Hapus semua", color = InkoraDanger)
                    }
                }
                entries.forEachIndexed { idx, entry ->
                    val isCurrent = idx == queueState.safeIndex
                    val isUsed = idx < queueState.safeIndex
                    Surface(
                        shape = RoundedCornerShape(8.dp),
                        color = if (isCurrent) InkoraTint else InkoraShade,
                        modifier = Modifier
                            .fillMaxWidth()
                            .clickable { onUpdateQueue(queueState.copy(activeIndex = idx)) }
                    ) {
                        Row(
                            modifier = Modifier.padding(horizontal = 10.dp, vertical = 6.dp),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(6.dp)
                        ) {
                            Text(
                                text = "${idx + 1}.",
                                style = MaterialTheme.typography.labelLarge,
                                color = if (isCurrent) InkoraBlue else InkoraMuted,
                                modifier = Modifier.width(24.dp)
                            )
                            ScriptEntryBadge(entry = entry)
                            Text(
                                text = entry.text,
                                style = MaterialTheme.typography.bodySmall,
                                color = if (isUsed) InkoraMuted else InkoraInk,
                                maxLines = 2,
                                overflow = TextOverflow.Ellipsis,
                                modifier = Modifier.weight(1f)
                            )
                            IconButton(
                                enabled = idx > 0,
                                onClick = { onUpdateQueue(queueState.moveLine(idx, idx - 1)) },
                                modifier = Modifier.size(28.dp)
                            ) {
                                Icon(Icons.Default.ArrowUpward, contentDescription = "Naik", modifier = Modifier.size(15.dp))
                            }
                            IconButton(
                                enabled = idx < queueState.lines.lastIndex,
                                onClick = { onUpdateQueue(queueState.moveLine(idx, idx + 1)) },
                                modifier = Modifier.size(28.dp)
                            ) {
                                Icon(Icons.Default.ArrowDownward, contentDescription = "Turun", modifier = Modifier.size(15.dp))
                            }
                            IconButton(
                                onClick = { onUpdateQueue(queueState.removeAt(idx)) },
                                modifier = Modifier.size(28.dp)
                            ) {
                                Icon(Icons.Default.Delete, contentDescription = "Hapus", tint = InkoraDanger, modifier = Modifier.size(15.dp))
                            }
                        }
                    }
                }
            }
            Spacer(Modifier.height(12.dp))
        }
    }
}

@Composable
private fun ScriptEntryBadge(entry: ScriptEntry) {
    val (bg, fg) = when {
        entry.isContinuation -> Color(0xFFEDE9FE) to Color(0xFF6D28D9)
        entry.kind == ScriptEntryKind.BOX -> Color(0xFFE0F2FE) to Color(0xFF0369A1)
        entry.kind == ScriptEntryKind.OUTSIDE -> Color(0xFFFEF3C7) to Color(0xFFB45309)
        entry.kind == ScriptEntryKind.SMALL -> Color(0xFFFCE7F3) to Color(0xFFBE185D)
        else -> Color(0xFFE0E8FF) to InkoraBlue
    }
    Surface(color = bg, shape = RoundedCornerShape(6.dp)) {
        Text(
            text = entry.displayBadge,
            style = MaterialTheme.typography.labelSmall,
            fontWeight = FontWeight.Bold,
            color = fg,
            modifier = Modifier.padding(horizontal = 6.dp, vertical = 2.dp),
            maxLines = 1
        )
    }
}

/**
 * Sheet **Gaya Balon** (`styles.js`: maks 60 preset per jenis, Gaya Utama, ekspor/impor `Inkora-Gaya.json`).
 */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun BubbleStylesSheet(
    styleStore: BubbleStyleStore,
    storeRevision: Int,
    selectedLayer: TextLayer?,
    autoStyles: Boolean,
    onToggleAutoStyles: (Boolean) -> Unit,
    onSaveStyleFromLayer: (BubbleKind, String, BubbleStyleData) -> Unit,
    onApplyStyleToLayer: (BubbleKind, BubbleStyleEntry) -> Unit,
    onSetPrimary: (BubbleKind, Int) -> Unit,
    onDeleteStyle: (BubbleKind, Int) -> Unit,
    onReloadAinzPresets: () -> Unit,
    onImportStylesJson: () -> Unit,
    onExportStylesJson: () -> Unit,
    onDismiss: () -> Unit
) {
    var activeKind by remember(selectedLayer?.id) {
        mutableStateOf(selectedLayer?.kind ?: selectedLayer?.bubble?.kind ?: BubbleKind.DIALOG)
    }
    val entries = remember(storeRevision, activeKind) { styleStore.listFor(activeKind) }
    var newStyleName by remember(activeKind, entries.size) {
        mutableStateOf("${BubbleStyleStore.kindLabelIndonesian(activeKind)} ${entries.size + 1}")
    }

    ModalBottomSheet(onDismissRequest = onDismiss) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .navigationBarsPadding()
                .verticalScroll(rememberScrollState())
                .padding(horizontal = 20.dp, vertical = 8.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp)
        ) {
            Text("Gaya Balon (Maks 60/jenis)", style = MaterialTheme.typography.titleMedium)

            Row(
                modifier = Modifier.horizontalScroll(rememberScrollState()),
                horizontalArrangement = Arrangement.spacedBy(6.dp)
            ) {
                BubbleKind.entries.forEach { kind ->
                    FilterChip(
                        selected = activeKind == kind,
                        onClick = { activeKind = kind },
                        label = { Text(BubbleStyleStore.kindLabelIndonesian(kind)) }
                    )
                }
            }

            Row(
                modifier = Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.SpaceBetween
            ) {
                Text("Pakai Gaya Utama otomatis per jenis", style = MaterialTheme.typography.bodyMedium)
                Switch(checked = autoStyles, onCheckedChange = onToggleAutoStyles)
            }

            if (selectedLayer != null) {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    OutlinedTextField(
                        value = newStyleName,
                        onValueChange = { newStyleName = it.take(48) },
                        label = { Text("Nama preset baru") },
                        singleLine = true,
                        modifier = Modifier.weight(1f)
                    )
                    Button(
                        enabled = newStyleName.isNotBlank(),
                        onClick = {
                            onSaveStyleFromLayer(activeKind, newStyleName, BubbleStyleData.fromLayer(selectedLayer))
                        }
                    ) {
                        Text("Simpan")
                    }
                }
            } else {
                Text(
                    "Pilih satu layer teks di kanvas untuk menyimpan gayanya sebagai preset.",
                    style = MaterialTheme.typography.bodySmall,
                    color = InkoraMuted
                )
            }

            HorizontalDivider(color = InkoraBorder)

            if (entries.isEmpty()) {
                Text(
                    "Belum ada preset tersimpan untuk ${BubbleStyleStore.kindLabelIndonesian(activeKind)}.",
                    style = MaterialTheme.typography.bodySmall,
                    color = InkoraMuted
                )
            } else {
                entries.forEachIndexed { idx, entry ->
                    val isPrimary = idx == 0
                    val fontDisp = id.impura.inkora.editor.InkoraFontManager.displayLabel(entry.style.fontFamily)
                    Surface(
                        shape = RoundedCornerShape(10.dp),
                        color = if (isPrimary) InkoraTint else InkoraShade,
                        modifier = Modifier.fillMaxWidth()
                    ) {
                        Row(
                            modifier = Modifier.padding(horizontal = 12.dp, vertical = 8.dp),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(8.dp)
                        ) {
                            Box(
                                modifier = Modifier
                                    .size(22.dp)
                                    .clip(CircleShape)
                                    .background(Color(parseHexToArgb(entry.style.colorHex) ?: 0xFF1B2336.toInt()))
                                    .border(1.dp, InkoraBorder, CircleShape)
                            )
                            Column(modifier = Modifier.weight(1f)) {
                                Text(
                                    text = entry.name + if (isPrimary) " • Utama" else "",
                                    style = MaterialTheme.typography.labelLarge,
                                    color = if (isPrimary) InkoraBlue else InkoraInk
                                )
                                Text(
                                    text = "$fontDisp • ${entry.style.size} px • ${entry.style.flow.labelId}",
                                    style = MaterialTheme.typography.bodySmall,
                                    color = InkoraMuted
                                )
                            }
                            if (!isPrimary) {
                                IconButton(
                                    onClick = { onSetPrimary(activeKind, idx) },
                                    modifier = Modifier.size(32.dp)
                                ) {
                                    Icon(Icons.Default.StarOutline, contentDescription = "Jadikan utama", modifier = Modifier.size(18.dp))
                                }
                            } else {
                                Icon(Icons.Default.Star, contentDescription = "Utama", tint = InkoraBlue, modifier = Modifier.size(18.dp))
                            }
                            if (selectedLayer != null) {
                                TextButton(onClick = { onApplyStyleToLayer(activeKind, entry) }) {
                                    Text("Pakai")
                                }
                            }
                            IconButton(
                                onClick = { onDeleteStyle(activeKind, idx) },
                                modifier = Modifier.size(32.dp)
                            ) {
                                Icon(Icons.Default.Delete, contentDescription = "Hapus gaya", tint = InkoraDanger, modifier = Modifier.size(18.dp))
                            }
                        }
                    }
                }
            }

            HorizontalDivider(color = InkoraBorder)

            OutlinedButton(onClick = onReloadAinzPresets, modifier = Modifier.fillMaxWidth()) {
                Icon(Icons.Default.RestartAlt, contentDescription = null, modifier = Modifier.size(16.dp))
                Spacer(Modifier.width(6.dp))
                Text("Muat Ulang Preset Ainz")
            }

            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                OutlinedButton(onClick = onImportStylesJson, modifier = Modifier.weight(1f)) {
                    Icon(Icons.Default.FileUpload, contentDescription = null, modifier = Modifier.size(16.dp))
                    Spacer(Modifier.width(4.dp))
                    Text("Impor JSON")
                }
                OutlinedButton(
                    enabled = styleStore.hasAnyStyles(),
                    onClick = onExportStylesJson,
                    modifier = Modifier.weight(1f)
                ) {
                    Icon(Icons.Default.FileDownload, contentDescription = null, modifier = Modifier.size(16.dp))
                    Spacer(Modifier.width(4.dp))
                    Text("Ekspor JSON")
                }
            }
            Spacer(Modifier.height(12.dp))
        }
    }
}

/**
 * Sheet manajemen **Multi-Halaman** (Tambah dari Galeri / Latihan, Duplikat, Hapus, Pindah halaman).
 */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun PagesSheet(
    pages: List<PageSummaryItem>,
    onSelectPage: (Int) -> Unit,
    onAddFromGallery: () -> Unit,
    onAddPracticePage: () -> Unit,
    onDuplicateCurrent: () -> Unit,
    onDeletePage: (Int) -> Unit,
    onDismiss: () -> Unit
) {
    ModalBottomSheet(onDismissRequest = onDismiss) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .navigationBarsPadding()
                .verticalScroll(rememberScrollState())
                .padding(horizontal = 20.dp, vertical = 8.dp),
            verticalArrangement = Arrangement.spacedBy(10.dp)
        ) {
            Text("Daftar Halaman (${pages.size})", style = MaterialTheme.typography.titleMedium)
            Text(
                "Halaman yang tidak aktif otomatis disimpan ke cache PNG lossless agar hemat RAM.",
                style = MaterialTheme.typography.bodySmall,
                color = InkoraMuted
            )

            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                Button(
                    onClick = {
                        onDismiss()
                        onAddFromGallery()
                    },
                    modifier = Modifier.weight(1f)
                ) {
                    Icon(Icons.Default.AddPhotoAlternate, contentDescription = null, modifier = Modifier.size(16.dp))
                    Spacer(Modifier.width(4.dp))
                    Text("+ Galeri")
                }
                OutlinedButton(
                    onClick = {
                        onDismiss()
                        onAddPracticePage()
                    },
                    modifier = Modifier.weight(1f)
                ) {
                    Icon(Icons.Default.Science, contentDescription = null, modifier = Modifier.size(16.dp))
                    Spacer(Modifier.width(4.dp))
                    Text("+ Latihan")
                }
                OutlinedButton(
                    onClick = {
                        onDismiss()
                        onDuplicateCurrent()
                    }
                ) {
                    Icon(Icons.Default.ContentCopy, contentDescription = "Duplikat", modifier = Modifier.size(16.dp))
                }
            }

            HorizontalDivider(color = InkoraBorder)

            pages.forEach { item ->
                Surface(
                    shape = RoundedCornerShape(10.dp),
                    color = if (item.isActive) InkoraTint else InkoraShade,
                    modifier = Modifier
                        .fillMaxWidth()
                        .border(
                            width = if (item.isActive) 1.5.dp else 1.dp,
                            color = if (item.isActive) InkoraBlue else InkoraBorder,
                            shape = RoundedCornerShape(10.dp)
                        )
                        .clickable {
                            onDismiss()
                            onSelectPage(item.index)
                        }
                ) {
                    Row(
                        modifier = Modifier.padding(horizontal = 12.dp, vertical = 10.dp),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.SpaceBetween
                    ) {
                        Column(modifier = Modifier.weight(1f)) {
                            Text(
                                text = "${item.index + 1}. ${item.title}" + if (item.isActive) " (Aktif)" else "",
                                style = MaterialTheme.typography.labelLarge,
                                fontWeight = if (item.isActive) FontWeight.Bold else FontWeight.Medium,
                                color = if (item.isActive) InkoraBlue else InkoraInk
                            )
                            Text(
                                text = "${item.width}×${item.height} • ${item.layerCount} teks • ${item.multiCount} antrean",
                                style = MaterialTheme.typography.bodySmall,
                                color = InkoraMuted
                            )
                        }
                        if (pages.size > 1) {
                            IconButton(
                                onClick = { onDeletePage(item.index) },
                                modifier = Modifier.size(32.dp)
                            ) {
                                Icon(Icons.Default.Delete, contentDescription = "Hapus halaman", tint = InkoraDanger, modifier = Modifier.size(18.dp))
                            }
                        }
                    }
                }
            }
            Spacer(Modifier.height(12.dp))
        }
    }
}
