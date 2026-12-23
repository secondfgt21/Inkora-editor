package id.impura.inkora.ui

import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.compose.ui.text.font.Font
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import id.impura.inkora.editor.BundledFont
import id.impura.inkora.editor.ExportManager
import id.impura.inkora.ui.editor.EditorScreen
import id.impura.inkora.ui.theme.InkoraTheme

/**
 * Titik masuk utama **Inkora Mobile** (Fase 4 — Finalisasi Mobile).
 */
class MainActivity : ComponentActivity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        enableEdgeToEdge()
        // Bersihkan cache halaman/undo/share yatim dari sesi sebelumnya tanpa menyentuh filesDir.
        ExportManager.cleanupOrphanCaches(cacheDir)

        val uiFont = runCatching {
            FontFamily(
                Font(BundledFont.DM_SANS_REGULAR.assetPath, assets, FontWeight.Normal),
                Font(BundledFont.DM_SANS_BOLD.assetPath, assets, FontWeight.Bold)
            )
        }.getOrDefault(FontFamily.SansSerif)

        setContent {
            InkoraTheme(uiFontFamily = uiFont) {
                EditorScreen()
            }
        }
    }
}
