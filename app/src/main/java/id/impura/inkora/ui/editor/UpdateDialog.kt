package id.impura.inkora.ui.editor

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import id.impura.inkora.BuildConfig
import id.impura.inkora.editor.AppUpdater
import id.impura.inkora.editor.RemoteVersionInfo
import id.impura.inkora.ui.theme.InkoraBlue
import id.impura.inkora.ui.theme.InkoraDanger
import id.impura.inkora.ui.theme.InkoraMuted

/**
 * Dialog **Update Tersedia** berbahasa Indonesia:
 * versi lama → baru, ukuran file, ringkasan `notes`, progress bar unduhan + Batal,
 * izin Unknown Sources (Android 8+), serta tombol Update Sekarang / Nanti / Lewati versi ini.
 */
@Composable
fun UpdateDialog(
    info: RemoteVersionInfo,
    isDownloading: Boolean,
    downloadProgress: Int,
    errorMessage: String?,
    needsInstallPermission: Boolean,
    downloadedReady: Boolean,
    onStartUpdate: () -> Unit,
    onCancelDownload: () -> Unit,
    onOpenInstallPermission: () -> Unit,
    onInstallDownloaded: () -> Unit,
    onSkipVersion: () -> Unit,
    onDismiss: () -> Unit
) {
    AlertDialog(
        onDismissRequest = { if (!isDownloading) onDismiss() },
        title = { Text("Pembaruan Inkora Tersedia") },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                Text(
                    text = "v${BuildConfig.VERSION_NAME} (${BuildConfig.VERSION_CODE}) → v${info.versionName} (${info.versionCode})",
                    style = MaterialTheme.typography.titleMedium,
                    color = InkoraBlue
                )
                Text(
                    text = "Ukuran unduhan: ${AppUpdater.formatFileSize(info.apkSize)}",
                    style = MaterialTheme.typography.bodySmall,
                    color = InkoraMuted
                )
                if (info.notes.isNotBlank()) {
                    Text(
                        text = "Catatan: ${info.notes}",
                        style = MaterialTheme.typography.bodyMedium
                    )
                }

                if (isDownloading) {
                    Spacer(Modifier.height(4.dp))
                    LinearProgressIndicator(
                        progress = { (downloadProgress.coerceIn(0, 100) / 100f) },
                        modifier = Modifier.fillMaxWidth()
                    )
                    Text(
                        text = "Mengunduh & memverifikasi SHA-256... $downloadProgress%",
                        style = MaterialTheme.typography.bodySmall,
                        color = InkoraMuted
                    )
                } else if (needsInstallPermission) {
                    Text(
                        text = "APK sudah diverifikasi. Aktifkan izin \"Instal aplikasi tidak dikenal\" untuk Inkora agar pembaruan dapat dipasang.",
                        style = MaterialTheme.typography.bodySmall
                    )
                }

                if (!errorMessage.isNullOrBlank()) {
                    Text(
                        text = errorMessage,
                        style = MaterialTheme.typography.bodySmall,
                        color = InkoraDanger
                    )
                }
            }
        },
        confirmButton = {
            when {
                isDownloading -> {
                    OutlinedButton(onClick = onCancelDownload) {
                        Text("Batal")
                    }
                }
                needsInstallPermission -> {
                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        OutlinedButton(onClick = onOpenInstallPermission) {
                            Text("Pengaturan")
                        }
                        if (downloadedReady) {
                            Button(onClick = onInstallDownloaded) {
                                Text("Lanjut Instal")
                            }
                        }
                    }
                }
                else -> {
                    Button(onClick = onStartUpdate) {
                        Text("Update Sekarang")
                    }
                }
            }
        },
        dismissButton = {
            if (!isDownloading) {
                Row(horizontalArrangement = Arrangement.spacedBy(4.dp)) {
                    TextButton(onClick = onSkipVersion) {
                        Text("Lewati versi ini")
                    }
                    TextButton(onClick = onDismiss) {
                        Text("Nanti")
                    }
                }
            }
        }
    )
}
