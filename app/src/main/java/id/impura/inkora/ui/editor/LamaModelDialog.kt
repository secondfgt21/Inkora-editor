package id.impura.inkora.ui.editor

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.AutoAwesome
import androidx.compose.material.icons.filled.CloudDownload
import androidx.compose.material.icons.filled.FolderOpen
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.Icon
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import id.impura.inkora.ai.LamaModelManager
import id.impura.inkora.ui.theme.InkoraDanger
import id.impura.inkora.ui.theme.InkoraMuted

/**
 * Dialog unduh / impor model **AI LaMa (ONNX)** 100% offline.
 * Muncul saat pengguna memilih `AI LaMa` atau menekan `Terapkan` ketika model belum terpasang.
 */
@Composable
fun LamaModelDialog(
    isDownloading: Boolean,
    downloadPercent: Int,
    downloadedBytes: Long,
    totalBytes: Long,
    errorMessage: String?,
    showUseSmartPlusAction: Boolean,
    onDownloadNow: () -> Unit,
    onCancelDownload: () -> Unit,
    onImportLocalOnnx: () -> Unit,
    onUseSmartPlus: () -> Unit,
    onDismiss: () -> Unit
) {
    val expectedSizeText = LamaModelManager.formatSizeMb(LamaModelManager.DEFAULT_MODEL_SIZE_BYTES)
    AlertDialog(
        onDismissRequest = { if (!isDownloading) onDismiss() },
        icon = { Icon(Icons.Default.AutoAwesome, contentDescription = null) },
        title = { Text("Model AI LaMa (Offline)") },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                Text(
                    "Inpainting AI LaMa berjalan 100% offline di HP Anda (gratis, tanpa server/kuota API) setelah model diunduh sekali (~$expectedSizeText).",
                    style = MaterialTheme.typography.bodyMedium
                )
                Text(
                    "Cocok untuk menghapus teks di atas panel sistem transparan, sinar efek, atau ilustrasi rumit.",
                    style = MaterialTheme.typography.bodySmall,
                    color = InkoraMuted
                )

                if (isDownloading) {
                    Spacer(Modifier.height(2.dp))
                    LinearProgressIndicator(
                        progress = { (downloadPercent.coerceIn(0, 100)) / 100f },
                        modifier = Modifier.fillMaxWidth()
                    )
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Text(
                            "Mengunduh model... $downloadPercent%",
                            style = MaterialTheme.typography.labelMedium
                        )
                        val totalLabel = if (totalBytes > 0L) LamaModelManager.formatSizeMb(totalBytes) else expectedSizeText
                        Text(
                            "${LamaModelManager.formatSizeMb(downloadedBytes)} / $totalLabel",
                            style = MaterialTheme.typography.bodySmall,
                            color = InkoraMuted
                        )
                    }
                } else {
                    OutlinedButton(
                        onClick = onImportLocalOnnx,
                        modifier = Modifier.fillMaxWidth()
                    ) {
                        Icon(Icons.Default.FolderOpen, contentDescription = null, modifier = Modifier.size(18.dp))
                        Spacer(Modifier.width(6.dp))
                        Text("Impor Berkas .onnx Lokal")
                    }
                }

                if (!errorMessage.isNullOrBlank()) {
                    Text(
                        errorMessage,
                        style = MaterialTheme.typography.bodySmall,
                        color = InkoraDanger
                    )
                }
            }
        },
        confirmButton = {
            if (isDownloading) {
                OutlinedButton(onClick = onCancelDownload) {
                    Text("Batal Unduh")
                }
            } else {
                Button(onClick = onDownloadNow) {
                    Icon(Icons.Default.CloudDownload, contentDescription = null, modifier = Modifier.size(18.dp))
                    Spacer(Modifier.width(6.dp))
                    Text("Unduh Sekarang")
                }
            }
        },
        dismissButton = {
            if (!isDownloading) {
                Row(horizontalArrangement = Arrangement.spacedBy(4.dp)) {
                    if (showUseSmartPlusAction) {
                        TextButton(onClick = onUseSmartPlus) {
                            Text("Pakai Smart+")
                        }
                    }
                    TextButton(onClick = onDismiss) {
                        Text("Tutup")
                    }
                }
            }
        }
    )
}
