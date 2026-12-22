package id.impura.inkora.ui

import android.content.res.AssetManager
import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Color as AndroidColor
import android.graphics.Paint
import android.graphics.RectF
import android.graphics.Typeface
import android.os.Bundle
import android.os.SystemClock
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.AutoFixHigh
import androidx.compose.material.icons.outlined.CheckCircle
import androidx.compose.material.icons.outlined.ErrorOutline
import androidx.compose.material.icons.outlined.Memory
import androidx.compose.material.icons.outlined.Refresh
import androidx.compose.material3.Button
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TopAppBar
import androidx.compose.material3.TopAppBarDefaults
import androidx.compose.runtime.Composable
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
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import id.impura.inkora.R
import id.impura.inkora.editor.BundledFont
import id.impura.inkora.engine.ImageEngine
import id.impura.inkora.engine.RustImageEngine
import id.impura.inkora.nativebridge.EngineResult
import id.impura.inkora.ui.theme.InkoraBlue
import id.impura.inkora.ui.theme.InkoraBorder
import id.impura.inkora.ui.theme.InkoraDanger
import id.impura.inkora.ui.theme.InkoraInk
import id.impura.inkora.ui.theme.InkoraMuted
import id.impura.inkora.ui.theme.InkoraShade
import id.impura.inkora.ui.theme.InkoraStage
import id.impura.inkora.ui.theme.InkoraTheme
import id.impura.inkora.ui.theme.InkoraTint
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

class MainActivity : ComponentActivity() {

    private val imageEngine: ImageEngine = RustImageEngine()

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        enableEdgeToEdge()

        val uiFontFamily = runCatching {
            val regular = Typeface.createFromAsset(assets, BundledFont.DM_SANS_REGULAR.assetPath)
            FontFamily(regular)
        }.getOrDefault(FontFamily.SansSerif)

        setContent {
            InkoraTheme(uiFontFamily = uiFontFamily) {
                Phase1DiagnosticScreen(imageEngine = imageEngine)
            }
        }
    }
}

private data class FontCheckItem(
    val bundledFont: BundledFont,
    val loaded: Boolean,
    val fontFamily: FontFamily
)

@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun Phase1DiagnosticScreen(imageEngine: ImageEngine) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()

    var engineStatus by remember { mutableStateOf("Memuat libinkora_core.so...") }
    var engineHealthy by remember { mutableStateOf<Boolean?>(null) }
    var fontChecks by remember { mutableStateOf<List<FontCheckItem>>(emptyList()) }
    var previewBitmap by remember { mutableStateOf<Bitmap?>(null) }
    var invertCount by remember { mutableIntStateOf(0) }
    var lastLatencyMs by remember { mutableStateOf<Long?>(null) }
    var errorBanner by remember { mutableStateOf<String?>(null) }
    var isProcessing by remember { mutableStateOf(false) }

    LaunchedEffect(Unit) {
        when (val ver = imageEngine.getEngineVersion()) {
            is EngineResult.Success -> {
                engineStatus = ver.data
                engineHealthy = true
            }
            is EngineResult.Failure -> {
                engineStatus = ver.message
                engineHealthy = false
            }
        }

        val checks = withContext(Dispatchers.IO) {
            loadAndVerifyBundledFonts(context.assets)
        }
        fontChecks = checks

        val sample = withContext(Dispatchers.Default) {
            createProceduralBubblePreview(context.assets)
        }
        previewBitmap = sample
    }

    Scaffold(
        topBar = {
            Column {
                TopAppBar(
                    colors = TopAppBarDefaults.topAppBarColors(
                        containerColor = Color.White,
                        titleContentColor = InkoraInk
                    ),
                    title = {
                        Row(verticalAlignment = Alignment.CenterVertically) {
                            Image(
                                painter = painterResource(id = R.drawable.ic_inkora_logo),
                                contentDescription = "Logo Inkora",
                                modifier = Modifier.size(32.dp)
                            )
                            Spacer(modifier = Modifier.width(10.dp))
                            Text(
                                text = "Inkora",
                                fontWeight = FontWeight.Bold,
                                fontSize = 20.sp
                            )
                            Spacer(modifier = Modifier.width(8.dp))
                            Surface(
                                color = InkoraTint,
                                shape = RoundedCornerShape(6.dp)
                            ) {
                                Text(
                                    text = "Mobile · Fase 1",
                                    color = InkoraBlue,
                                    fontWeight = FontWeight.Bold,
                                    fontSize = 11.sp,
                                    modifier = Modifier.padding(horizontal = 7.dp, vertical = 2.dp)
                                )
                            }
                        }
                    }
                )
                HorizontalDivider(color = InkoraBorder)
            }
        },
        containerColor = InkoraStage
    ) { innerPadding ->
        Column(
            modifier = Modifier
                .fillMaxSize()
                .padding(innerPadding)
                .verticalScroll(rememberScrollState())
                .padding(16.dp),
            verticalArrangement = Arrangement.spacedBy(14.dp)
        ) {
            // 1. Kartu Status Rust JNI Engine
            Card(
                colors = CardDefaults.cardColors(containerColor = Color.White),
                border = BorderStroke(1.dp, InkoraBorder),
                shape = RoundedCornerShape(12.dp),
                modifier = Modifier.fillMaxWidth()
            ) {
                Column(
                    modifier = Modifier.padding(16.dp),
                    verticalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Icon(
                            imageVector = Icons.Outlined.Memory,
                            contentDescription = null,
                            tint = InkoraBlue,
                            modifier = Modifier.size(20.dp)
                        )
                        Spacer(modifier = Modifier.width(8.dp))
                        Text(
                            text = "Status Rust Core & JNI Bridge",
                            style = MaterialTheme.typography.titleMedium
                        )
                    }
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        val icon = if (engineHealthy == false) {
                            Icons.Outlined.ErrorOutline
                        } else {
                            Icons.Outlined.CheckCircle
                        }
                        val tint = when (engineHealthy) {
                            true -> Color(0xFF18BD84)
                            false -> InkoraDanger
                            null -> InkoraMuted
                        }
                        Icon(
                            imageVector = icon,
                            contentDescription = null,
                            tint = tint,
                            modifier = Modifier.size(18.dp)
                        )
                        Spacer(modifier = Modifier.width(8.dp))
                        Text(
                            text = engineStatus,
                            style = MaterialTheme.typography.bodyMedium
                        )
                    }
                    Text(
                        text = "Target ABI: arm64-v8a • 16 KB Page Aligned • Dispatchers.Default",
                        style = MaterialTheme.typography.bodySmall
                    )
                }
            }

            // 2. Kartu Uji Piksel RGBA Kotlin <-> JNI <-> Rust
            Card(
                colors = CardDefaults.cardColors(containerColor = Color.White),
                border = BorderStroke(1.dp, InkoraBorder),
                shape = RoundedCornerShape(12.dp),
                modifier = Modifier.fillMaxWidth()
            ) {
                Column(
                    modifier = Modifier.padding(16.dp),
                    verticalArrangement = Arrangement.spacedBy(12.dp)
                ) {
                    Text(
                        text = "Uji Piksel Pratinjau (invert_rgba_preview)",
                        style = MaterialTheme.typography.titleMedium
                    )
                    Text(
                        text = "Mengirim buffer Straight RGBA8 ke Rust melalui JNI dengan perlindungan catch_unwind di thread pekerja.",
                        style = MaterialTheme.typography.bodySmall
                    )

                    Box(
                        modifier = Modifier
                            .fillMaxWidth()
                            .height(190.dp)
                            .clip(RoundedCornerShape(10.dp))
                            .background(InkoraStage),
                        contentAlignment = Alignment.Center
                    ) {
                        val bmp = previewBitmap
                        if (bmp != null) {
                            Image(
                                bitmap = bmp.asImageBitmap(),
                                contentDescription = "Pratinjau balon komik",
                                contentScale = ContentScale.Fit,
                                modifier = Modifier
                                    .fillMaxSize()
                                    .padding(12.dp)
                            )
                        }
                    }

                    if (errorBanner != null) {
                        Surface(
                            color = Color(0xFFFFF1F4),
                            shape = RoundedCornerShape(8.dp),
                            modifier = Modifier.fillMaxWidth()
                        ) {
                            Text(
                                text = errorBanner ?: "",
                                color = InkoraDanger,
                                style = MaterialTheme.typography.bodySmall,
                                modifier = Modifier.padding(10.dp)
                            )
                        }
                    }

                    val statsText = buildString {
                        append("Jumlah eksekusi JNI: $invertCount kali")
                        lastLatencyMs?.let { append(" • Waktu: $it ms") }
                    }
                    Text(
                        text = statsText,
                        style = MaterialTheme.typography.bodySmall
                    )

                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.spacedBy(10.dp)
                    ) {
                        Button(
                            enabled = !isProcessing && previewBitmap != null,
                            onClick = {
                                val current = previewBitmap ?: return@Button
                                isProcessing = true
                                errorBanner = null
                                scope.launch {
                                    val t0 = SystemClock.elapsedRealtime()
                                    when (val res = imageEngine.invertPreviewBitmap(current)) {
                                        is EngineResult.Success -> {
                                            lastLatencyMs = SystemClock.elapsedRealtime() - t0
                                            previewBitmap = res.data
                                            invertCount += 1
                                        }
                                        is EngineResult.Failure -> {
                                            errorBanner = res.message
                                        }
                                    }
                                    isProcessing = false
                                }
                            },
                            modifier = Modifier.weight(1f),
                            shape = RoundedCornerShape(8.dp)
                        ) {
                            Icon(
                                imageVector = Icons.Outlined.AutoFixHigh,
                                contentDescription = null,
                                modifier = Modifier.size(18.dp)
                            )
                            Spacer(modifier = Modifier.width(6.dp))
                            Text("Invert Piksel (Rust)")
                        }

                        OutlinedButton(
                            enabled = !isProcessing,
                            onClick = {
                                scope.launch {
                                    previewBitmap = withContext(Dispatchers.Default) {
                                        createProceduralBubblePreview(context.assets)
                                    }
                                    invertCount = 0
                                    lastLatencyMs = null
                                    errorBanner = null
                                }
                            },
                            shape = RoundedCornerShape(8.dp)
                        ) {
                            Icon(
                                imageVector = Icons.Outlined.Refresh,
                                contentDescription = "Reset",
                                modifier = Modifier.size(18.dp)
                            )
                        }
                    }
                }
            }

            // 3. Kartu Verifikasi 7 Font Lokal di assets/fonts/
            Card(
                colors = CardDefaults.cardColors(containerColor = Color.White),
                border = BorderStroke(1.dp, InkoraBorder),
                shape = RoundedCornerShape(12.dp),
                modifier = Modifier.fillMaxWidth()
            ) {
                Column(
                    modifier = Modifier.padding(16.dp),
                    verticalArrangement = Arrangement.spacedBy(10.dp)
                ) {
                    val loadedCount = fontChecks.count { it.loaded }
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Text(
                            text = "Verifikasi 7 Font Lokal (.ttf)",
                            style = MaterialTheme.typography.titleMedium
                        )
                        Surface(
                            color = InkoraShade,
                            shape = RoundedCornerShape(6.dp)
                        ) {
                            Text(
                                text = "$loadedCount / ${BundledFont.entries.size} siap",
                                style = MaterialTheme.typography.bodySmall,
                                fontWeight = FontWeight.Bold,
                                color = InkoraBlue,
                                modifier = Modifier.padding(horizontal = 8.dp, vertical = 3.dp)
                            )
                        }
                    }

                    fontChecks.forEach { item ->
                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .clip(RoundedCornerShape(8.dp))
                                .background(InkoraShade)
                                .padding(horizontal = 12.dp, vertical = 9.dp),
                            horizontalArrangement = Arrangement.SpaceBetween,
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            Column(modifier = Modifier.weight(1f)) {
                                Text(
                                    text = "${item.bundledFont.familyName} — Halo Inkora!",
                                    fontFamily = item.fontFamily,
                                    fontSize = 15.sp,
                                    color = InkoraInk
                                )
                                Text(
                                    text = item.bundledFont.assetPath,
                                    style = MaterialTheme.typography.bodySmall
                                )
                            }
                            Text(
                                text = if (item.loaded) "OK" else "GAGAL",
                                fontWeight = FontWeight.Bold,
                                fontSize = 12.sp,
                                color = if (item.loaded) Color(0xFF18BD84) else InkoraDanger
                            )
                        }
                    }
                }
            }
        }
    }
}

private fun loadAndVerifyBundledFonts(assets: AssetManager): List<FontCheckItem> =
    BundledFont.entries.map { font ->
        val typeface = runCatching { Typeface.createFromAsset(assets, font.assetPath) }.getOrNull()
        FontCheckItem(
            bundledFont = font,
            loaded = typeface != null,
            fontFamily = if (typeface != null) FontFamily(typeface) else FontFamily.Default
        )
    }

/**
 * Menggambar sampel panel & balon bicara komik prosedural (`420 x 230` px)
 * tanpa menyertakan berkas gambar besar (`senja.png`) ke dalam APK.
 */
private fun createProceduralBubblePreview(assets: AssetManager): Bitmap {
    val w = 420
    val h = 230
    val bmp = Bitmap.createBitmap(w, h, Bitmap.Config.ARGB_8888)
    val canvas = Canvas(bmp)
    val paint = Paint(Paint.ANTI_ALIAS_FLAG)

    // Latar panel biru-ungu lembut bergaya webtoon
    paint.style = Paint.Style.FILL
    paint.color = AndroidColor.rgb(48, 95, 241)
    canvas.drawRoundRect(RectF(8f, 8f, w - 8f, h - 8f), 22f, 22f, paint)

    // Garis aksen diagonal latar
    paint.color = AndroidColor.argb(45, 255, 255, 255)
    paint.strokeWidth = 3f
    for (i in -3..12) {
        canvas.drawLine(i * 42f, 8f, i * 42f + 90f, h - 8f, paint)
    }

    // Badan balon dialog putih + garis luar tinta gelap
    val bubbleRect = RectF(58f, 34f, w - 58f, h - 42f)
    paint.style = Paint.Style.FILL
    paint.color = AndroidColor.WHITE
    canvas.drawOval(bubbleRect, paint)

    paint.style = Paint.Style.STROKE
    paint.strokeWidth = 5f
    paint.color = AndroidColor.rgb(27, 35, 54)
    canvas.drawOval(bubbleRect, paint)

    // Teks dialog dengan InkoraComic.ttf
    val comicTypeface = runCatching {
        Typeface.createFromAsset(assets, BundledFont.INKORA_COMIC.assetPath)
    }.getOrDefault(Typeface.DEFAULT_BOLD)

    paint.style = Paint.Style.FILL
    paint.typeface = comicTypeface
    paint.textAlign = Paint.Align.CENTER
    paint.textSize = 24f
    paint.color = AndroidColor.rgb(22, 24, 32)
    canvas.drawText("INKORA MOBILE", w / 2f, 106f, paint)
    paint.textSize = 18f
    canvas.drawText("RUST + COMPOSE SIAP!", w / 2f, 138f, paint)

    return bmp
}
