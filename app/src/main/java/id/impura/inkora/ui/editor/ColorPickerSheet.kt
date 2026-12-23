package id.impura.inkora.ui.editor

import android.graphics.Color as AndroidColor
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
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
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Button
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Slider
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.unit.dp
import id.impura.inkora.editor.INKORA_PALETTE_ARGB
import id.impura.inkora.ui.theme.InkoraBlue
import id.impura.inkora.ui.theme.InkoraBorder
import kotlin.math.roundToInt

fun argbToHex(argb: Int): String = String.format("#%06X", argb and 0x00FFFFFF)

fun parseHexToArgb(hex: String): Int? {
    val clean = hex.trim().removePrefix("#")
    val expanded = when (clean.length) {
        3 -> clean.map { "$it$it" }.joinToString("")
        6 -> clean
        else -> return null
    }
    val rgb = expanded.toIntOrNull(16) ?: return null
    return (0xFF shl 24) or rgb
}

/**
 * Sheet pemilih warna Inkora: 14 swatch palet resmi, kontrol HSV, dan input HEX.
 */
@OptIn(ExperimentalMaterial3Api::class, ExperimentalLayoutApi::class)
@Composable
fun ColorPickerSheet(
    title: String,
    initialArgb: Int,
    onDismiss: () -> Unit,
    onColorSelected: (Int) -> Unit,
    onPickEyedropper: (() -> Unit)? = null
) {
    val initialHsv = remember(initialArgb) {
        FloatArray(3).also { AndroidColor.colorToHSV(initialArgb, it) }
    }
    var hue by remember(initialArgb) { mutableFloatStateOf(initialHsv[0]) }
    var sat by remember(initialArgb) { mutableFloatStateOf(initialHsv[1]) }
    var value by remember(initialArgb) { mutableFloatStateOf(initialHsv[2]) }
    var hexText by remember(initialArgb) { mutableStateOf(argbToHex(initialArgb)) }

    val currentArgb = AndroidColor.HSVToColor(floatArrayOf(hue, sat, value))

    fun applyArgb(argb: Int) {
        val hsv = FloatArray(3)
        AndroidColor.colorToHSV(argb, hsv)
        hue = hsv[0]
        sat = hsv[1]
        value = hsv[2]
        hexText = argbToHex(argb)
    }

    ModalBottomSheet(onDismissRequest = onDismiss) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .navigationBarsPadding()
                .padding(horizontal = 20.dp, vertical = 8.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp)
        ) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.SpaceBetween
            ) {
                Text(title, style = MaterialTheme.typography.titleMedium)
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    if (onPickEyedropper != null) {
                        OutlinedButton(
                            onClick = {
                                onDismiss()
                                onPickEyedropper()
                            }
                        ) {
                            Text("Pipet")
                        }
                    }
                    Box(
                        modifier = Modifier
                            .size(28.dp)
                            .clip(CircleShape)
                            .background(Color(currentArgb))
                            .border(1.dp, InkoraBorder, CircleShape)
                    )
                    Text(argbToHex(currentArgb), style = MaterialTheme.typography.bodySmall)
                }
            }

            // 14 Swatch Palet Inkora
            FlowRow(
                horizontalArrangement = Arrangement.spacedBy(10.dp),
                verticalArrangement = Arrangement.spacedBy(10.dp)
            ) {
                INKORA_PALETTE_ARGB.forEach { swatch ->
                    val selected = (swatch and 0x00FFFFFF) == (currentArgb and 0x00FFFFFF)
                    Box(
                        modifier = Modifier
                            .size(34.dp)
                            .clip(CircleShape)
                            .background(Color(swatch))
                            .border(
                                width = if (selected) 3.dp else 1.dp,
                                color = if (selected) InkoraBlue else InkoraBorder,
                                shape = CircleShape
                            )
                            .clickable { applyArgb(swatch) }
                    )
                }
            }

            // Kontrol HSV
            Column(verticalArrangement = Arrangement.spacedBy(2.dp)) {
                Text("Hue (${hue.roundToInt()}°)", style = MaterialTheme.typography.bodySmall)
                Slider(
                    value = hue,
                    onValueChange = {
                        hue = it
                        hexText = argbToHex(AndroidColor.HSVToColor(floatArrayOf(hue, sat, value)))
                    },
                    valueRange = 0f..360f
                )
                Text("Saturasi (${(sat * 100).roundToInt()}%)", style = MaterialTheme.typography.bodySmall)
                Slider(
                    value = sat,
                    onValueChange = {
                        sat = it
                        hexText = argbToHex(AndroidColor.HSVToColor(floatArrayOf(hue, sat, value)))
                    },
                    valueRange = 0f..1f
                )
                Text("Kecerahan (${(value * 100).roundToInt()}%)", style = MaterialTheme.typography.bodySmall)
                Slider(
                    value = value,
                    onValueChange = {
                        value = it
                        hexText = argbToHex(AndroidColor.HSVToColor(floatArrayOf(hue, sat, value)))
                    },
                    valueRange = 0f..1f
                )
            }

            // Input HEX
            OutlinedTextField(
                value = hexText,
                onValueChange = { input ->
                    hexText = input
                    parseHexToArgb(input)?.let { parsed ->
                        val hsv = FloatArray(3)
                        AndroidColor.colorToHSV(parsed, hsv)
                        hue = hsv[0]
                        sat = hsv[1]
                        value = hsv[2]
                    }
                },
                label = { Text("Kode HEX (#RRGGBB)") },
                singleLine = true,
                shape = RoundedCornerShape(10.dp),
                modifier = Modifier.fillMaxWidth()
            )

            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(12.dp)
            ) {
                OutlinedButton(
                    onClick = onDismiss,
                    modifier = Modifier.weight(1f)
                ) {
                    Text("Batal")
                }
                Button(
                    onClick = {
                        onColorSelected(currentArgb)
                        onDismiss()
                    },
                    modifier = Modifier.weight(1f)
                ) {
                    Text("Terapkan")
                }
            }
            Spacer(Modifier.height(8.dp))
        }
    }
}
