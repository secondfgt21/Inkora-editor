package id.impura.inkora.ui.editor

import android.os.Build
import androidx.compose.foundation.layout.Arrangement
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
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.AutoAwesome
import androidx.compose.material.icons.filled.CloudDownload
import androidx.compose.material.icons.filled.Collections
import androidx.compose.material.icons.filled.DeleteOutline
import androidx.compose.material.icons.filled.FolderOpen
import androidx.compose.material.icons.filled.Save
import androidx.compose.material.icons.filled.SaveAlt
import androidx.compose.material.icons.filled.Science
import androidx.compose.material.icons.filled.Share
import androidx.compose.material.icons.filled.SystemUpdate
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FilterChip
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Slider
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import id.impura.inkora.BuildConfig
import id.impura.inkora.ai.LamaModelInfo
import id.impura.inkora.ai.LamaModelManager
import id.impura.inkora.ai.LamaModelStatus
import id.impura.inkora.editor.ExportMode
import id.impura.inkora.ui.theme.InkoraBorder
import id.impura.inkora.ui.theme.InkoraDanger
import id.impura.inkora.ui.theme.InkoraMuted
import id.impura.inkora.ui.theme.InkoraShade
import kotlin.math.roundToInt

/**
 * Sheet **Ekspor 5 Mode** (`PNG`, `JPEG`, `WebP`, `PNG Teks Transparan`, `PNG Latar Tanpa Teks`)
 * pada resolusi penuh + simpan ke Galeri (`MediaStore` API 29+ / `CreateDocument` API 26–28) & Sharesheet.
 */
@OptIn(ExperimentalMaterial3Api::class, ExperimentalLayoutApi::class)
@Composable
fun ExportSheet(
    pageCount: Int,
    activePageWidth: Int,
    activePageHeight: Int,
    onExportToGallery: (mode: ExportMode, quality: Int, allPages: Boolean) -> Unit,
    onShareCurrentPage: (mode: ExportMode, quality: Int) -> Unit,
    onDismiss: () -> Unit
) {
    var selectedMode by remember { mutableStateOf(ExportMode.PNG) }
    var quality by remember { mutableIntStateOf(92) }
    var exportAllPages by remember { mutableStateOf(false) }

    ModalBottomSheet(onDismissRequest = onDismiss) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .navigationBarsPadding()
                .verticalScroll(rememberScrollState())
                .padding(horizontal = 20.dp, vertical = 8.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp)
        ) {
            Text("Ekspor Resolusi Penuh", style = MaterialTheme.typography.titleMedium)
            Text(
                "Halaman aktif: ${activePageWidth}×${activePageHeight} px" +
                    if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) " • Disimpan ke Pictures/Inkora"
                    else " • Pilih folder tujuan penyimpanan",
                style = MaterialTheme.typography.bodySmall,
                color = InkoraMuted
            )

            Text("Format & Mode", style = MaterialTheme.typography.labelLarge)
            FlowRow(
                horizontalArrangement = Arrangement.spacedBy(6.dp),
                verticalArrangement = Arrangement.spacedBy(6.dp)
            ) {
                ExportMode.entries.forEach { mode ->
                    FilterChip(
                        selected = selectedMode == mode,
                        onClick = { selectedMode = mode },
                        label = { Text(mode.labelId) }
                    )
                }
            }

            if (selectedMode.supportsQuality) {
                Text("Kualitas kompresi: $quality%", style = MaterialTheme.typography.bodySmall)
                Slider(
                    value = quality.toFloat(),
                    onValueChange = { quality = it.roundToInt() },
                    valueRange = 70f..100f
                )
            }

            if (pageCount > 1 && Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
                HorizontalDivider(color = InkoraBorder)
                Text("Cakupan Halaman", style = MaterialTheme.typography.labelLarge)
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    FilterChip(
                        selected = !exportAllPages,
                        onClick = { exportAllPages = false },
                        label = { Text("Halaman aktif") }
                    )
                    FilterChip(
                        selected = exportAllPages,
                        onClick = { exportAllPages = true },
                        label = { Text("Semua halaman ($pageCount)") }
                    )
                }
            }

            HorizontalDivider(color = InkoraBorder)

            Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                Button(
                    onClick = {
                        onDismiss()
                        onExportToGallery(selectedMode, quality, exportAllPages)
                    },
                    modifier = Modifier.weight(1f)
                ) {
                    Icon(Icons.Default.SaveAlt, contentDescription = null, modifier = Modifier.size(18.dp))
                    Spacer(Modifier.width(6.dp))
                    Text(if (exportAllPages) "Simpan ($pageCount)" else "Simpan")
                }
                OutlinedButton(
                    onClick = {
                        onDismiss()
                        onShareCurrentPage(selectedMode, quality)
                    },
                    modifier = Modifier.weight(1f)
                ) {
                    Icon(Icons.Default.Share, contentDescription = null, modifier = Modifier.size(18.dp))
                    Spacer(Modifier.width(6.dp))
                    Text("Bagikan")
                }
            }
            Spacer(Modifier.height(12.dp))
        }
    }
}

/**
 * Sheet **Proyek `.inkora` & Impor Multi-Gambar** + info versi aplikasi & `inkora_core` Rust.
 */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun ProjectSheet(
    projectTitle: String,
    pageCount: Int,
    hasUnsavedChanges: Boolean,
    rustEngineVersion: String,
    isCheckingUpdate: Boolean,
    lamaModelInfo: LamaModelInfo? = null,
    isDownloadingLama: Boolean = false,
    lamaDownloadPercent: Int = 0,
    onTitleChange: (String) -> Unit,
    onSaveProject: () -> Unit,
    onOpenProject: () -> Unit,
    onImportMultipleImages: () -> Unit,
    onNewPracticeProject: () -> Unit,
    onDownloadLamaModel: () -> Unit = {},
    onCancelLamaDownload: () -> Unit = {},
    onImportLamaModel: () -> Unit = {},
    onDeleteLamaModel: () -> Unit = {},
    onCheckUpdate: () -> Unit,
    onDismiss: () -> Unit
) {
    var confirmDeleteLama by remember { mutableStateOf(false) }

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
                Text("Proyek Inkora (.inkora)", style = MaterialTheme.typography.titleMedium)
                if (hasUnsavedChanges) {
                    Text("Belum disimpan", style = MaterialTheme.typography.bodySmall, color = InkoraMuted)
                }
            }

            OutlinedTextField(
                value = projectTitle,
                onValueChange = { onTitleChange(it.take(64)) },
                label = { Text("Nama proyek") },
                singleLine = true,
                modifier = Modifier.fillMaxWidth()
            )

            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                Button(
                    onClick = {
                        onDismiss()
                        onSaveProject()
                    },
                    modifier = Modifier.weight(1f)
                ) {
                    Icon(Icons.Default.Save, contentDescription = null, modifier = Modifier.size(18.dp))
                    Spacer(Modifier.width(6.dp))
                    Text("Simpan .inkora")
                }
                OutlinedButton(
                    onClick = {
                        onDismiss()
                        onOpenProject()
                    },
                    modifier = Modifier.weight(1f)
                ) {
                    Icon(Icons.Default.FolderOpen, contentDescription = null, modifier = Modifier.size(18.dp))
                    Spacer(Modifier.width(6.dp))
                    Text("Buka .inkora")
                }
            }

            OutlinedButton(
                onClick = {
                    onDismiss()
                    onImportMultipleImages()
                },
                modifier = Modifier.fillMaxWidth()
            ) {
                Icon(Icons.Default.Collections, contentDescription = null, modifier = Modifier.size(18.dp))
                Spacer(Modifier.width(6.dp))
                Text("Impor Banyak Gambar Sekaligus (Multi-Halaman)")
            }

            OutlinedButton(
                onClick = {
                    onDismiss()
                    onNewPracticeProject()
                },
                modifier = Modifier.fillMaxWidth()
            ) {
                Icon(Icons.Default.Science, contentDescription = null, modifier = Modifier.size(18.dp))
                Spacer(Modifier.width(6.dp))
                Text("Muat Ulang Halaman Latihan Multi V5")
            }

            if (lamaModelInfo != null) {
                HorizontalDivider(color = InkoraBorder)
                Surface(color = InkoraShade, shape = MaterialTheme.shapes.medium, modifier = Modifier.fillMaxWidth()) {
                    Column(
                        modifier = Modifier.padding(12.dp),
                        verticalArrangement = Arrangement.spacedBy(6.dp)
                    ) {
                        Row(
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(6.dp)
                        ) {
                            Icon(Icons.Default.AutoAwesome, contentDescription = null, modifier = Modifier.size(18.dp))
                            Text("Model AI Offline (LaMa)", style = MaterialTheme.typography.labelLarge)
                        }
                        val statusText = when {
                            isDownloadingLama -> "Mengunduh model... $lamaDownloadPercent%"
                            lamaModelInfo.status == LamaModelStatus.READY ->
                                "Siap • ${LamaModelManager.formatSizeMb(lamaModelInfo.fileSizeBytes)} (${lamaModelInfo.modelName})"
                            else ->
                                "Belum diunduh (~${LamaModelManager.formatSizeMb(LamaModelManager.DEFAULT_MODEL_SIZE_BYTES)}, 100% offline setelah unduh)"
                        }
                        Text(statusText, style = MaterialTheme.typography.bodySmall, color = InkoraMuted)
                        if (isDownloadingLama) {
                            LinearProgressIndicator(
                                progress = { (lamaDownloadPercent.coerceIn(0, 100)) / 100f },
                                modifier = Modifier.fillMaxWidth()
                            )
                            OutlinedButton(
                                onClick = onCancelLamaDownload,
                                modifier = Modifier.fillMaxWidth()
                            ) {
                                Text("Batal Unduh Model")
                            }
                        } else {
                            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                                if (lamaModelInfo.status != LamaModelStatus.READY) {
                                    Button(
                                        onClick = onDownloadLamaModel,
                                        modifier = Modifier.weight(1f)
                                    ) {
                                        Icon(Icons.Default.CloudDownload, contentDescription = null, modifier = Modifier.size(16.dp))
                                        Spacer(Modifier.width(4.dp))
                                        Text("Unduh Model")
                                    }
                                }
                                OutlinedButton(
                                    onClick = onImportLamaModel,
                                    modifier = Modifier.weight(1f)
                                ) {
                                    Icon(Icons.Default.FolderOpen, contentDescription = null, modifier = Modifier.size(16.dp))
                                    Spacer(Modifier.width(4.dp))
                                    Text("Impor .onnx")
                                }
                                if (lamaModelInfo.status == LamaModelStatus.READY) {
                                    OutlinedButton(
                                        onClick = { confirmDeleteLama = true }
                                    ) {
                                        Icon(
                                            Icons.Default.DeleteOutline,
                                            contentDescription = "Hapus Model",
                                            tint = InkoraDanger,
                                            modifier = Modifier.size(16.dp)
                                        )
                                        Spacer(Modifier.width(4.dp))
                                        Text("Hapus", color = InkoraDanger)
                                    }
                                }
                            }
                        }
                    }
                }
            }

            HorizontalDivider(color = InkoraBorder)

            Surface(color = InkoraShade, shape = MaterialTheme.shapes.medium, modifier = Modifier.fillMaxWidth()) {
                Column(
                    modifier = Modifier.padding(12.dp),
                    verticalArrangement = Arrangement.spacedBy(4.dp)
                ) {
                    Text(
                        "Inkora Mobile v${BuildConfig.VERSION_NAME} (${BuildConfig.VERSION_CODE}) • $pageCount halaman aktif",
                        style = MaterialTheme.typography.labelLarge
                    )
                    Text(
                        "Mesin: $rustEngineVersion",
                        style = MaterialTheme.typography.bodySmall,
                        color = InkoraMuted
                    )
                    Text(
                        "Gaya balon & font impor disimpan lokal di perangkat. Simpan berkas .inkora secara berkala untuk cadangan proyek multi-halaman.",
                        style = MaterialTheme.typography.bodySmall,
                        color = InkoraMuted
                    )
                    Spacer(Modifier.height(4.dp))
                    OutlinedButton(
                        onClick = onCheckUpdate,
                        enabled = !isCheckingUpdate,
                        modifier = Modifier.fillMaxWidth()
                    ) {
                        if (isCheckingUpdate) {
                            CircularProgressIndicator(
                                modifier = Modifier.size(16.dp),
                                strokeWidth = 2.dp
                            )
                            Spacer(Modifier.width(8.dp))
                            Text("Memeriksa Pembaruan...")
                        } else {
                            Icon(Icons.Default.SystemUpdate, contentDescription = null, modifier = Modifier.size(18.dp))
                            Spacer(Modifier.width(6.dp))
                            Text("Cek Update")
                        }
                    }
                }
            }
            Spacer(Modifier.height(12.dp))
        }
    }

    if (confirmDeleteLama) {
        AlertDialog(
            onDismissRequest = { confirmDeleteLama = false },
            title = { Text("Hapus Model AI LaMa?") },
            text = { Text("Berkas model offline (~${LamaModelManager.formatSizeMb(lamaModelInfo?.fileSizeBytes ?: 0L)}) akan dihapus dari penyimpanan HP. Anda dapat mengunduh atau mengimpornya lagi kapan saja.") },
            confirmButton = {
                Button(onClick = {
                    confirmDeleteLama = false
                    onDeleteLamaModel()
                }) {
                    Text("Hapus Model")
                }
            },
            dismissButton = {
                TextButton(onClick = { confirmDeleteLama = false }) {
                    Text("Batal")
                }
            }
        )
    }
}

/** Dialog konfirmasi saat mengganti/menutup proyek yang memiliki perubahan belum disimpan. */
@Composable
fun UnsavedChangesDialog(
    title: String,
    message: String,
    confirmLabel: String,
    onConfirm: () -> Unit,
    onDismiss: () -> Unit
) {
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text(title) },
        text = { Text(message) },
        confirmButton = {
            TextButton(onClick = onConfirm) {
                Text(confirmLabel)
            }
        },
        dismissButton = {
            TextButton(onClick = onDismiss) {
                Text("Batal")
            }
        }
    )
}
