package id.impura.inkora.ui.theme

import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.lightColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.sp

// Palet warna resmi Inkora V5 (dari reference/Inkora-editor-main/inkora.css)
val InkoraBlue = Color(0xFF305FF1)
val InkoraBlueDark = Color(0xFF224ED9)
val InkoraInk = Color(0xFF1B2336)
val InkoraMuted = Color(0xFF626E82)
val InkoraBorder = Color(0xFFE1E5ED)
val InkoraField = Color(0xFFDBE0E9)
val InkoraTint = Color(0xFFEDF3FF)
val InkoraShade = Color(0xFFF4F6FA)
val InkoraStage = Color(0xFFEBEDF3)
val InkoraDanger = Color(0xFFC5354E)

private val InkoraLightColorScheme = lightColorScheme(
    primary = InkoraBlue,
    onPrimary = Color.White,
    primaryContainer = InkoraTint,
    onPrimaryContainer = InkoraBlueDark,
    secondary = InkoraInk,
    onSecondary = Color.White,
    secondaryContainer = InkoraShade,
    onSecondaryContainer = InkoraInk,
    background = Color.White,
    onBackground = InkoraInk,
    surface = Color.White,
    onSurface = InkoraInk,
    surfaceVariant = InkoraShade,
    onSurfaceVariant = InkoraMuted,
    outline = InkoraBorder,
    outlineVariant = InkoraField,
    error = InkoraDanger,
    onError = Color.White,
    inverseSurface = InkoraInk,
    inverseOnSurface = Color.White,
    inversePrimary = Color(0xFF7CA0FF)
)

@Composable
fun InkoraTheme(
    uiFontFamily: FontFamily = FontFamily.SansSerif,
    content: @Composable () -> Unit
) {
    val typography = MaterialTheme.typography.copy(
        titleLarge = TextStyle(
            fontFamily = uiFontFamily,
            fontWeight = FontWeight.Bold,
            fontSize = 20.sp,
            color = InkoraInk
        ),
        titleMedium = TextStyle(
            fontFamily = uiFontFamily,
            fontWeight = FontWeight.Bold,
            fontSize = 15.sp,
            color = InkoraInk
        ),
        bodyMedium = TextStyle(
            fontFamily = uiFontFamily,
            fontWeight = FontWeight.Normal,
            fontSize = 14.sp,
            color = InkoraInk
        ),
        bodySmall = TextStyle(
            fontFamily = uiFontFamily,
            fontWeight = FontWeight.Normal,
            fontSize = 12.sp,
            color = InkoraMuted
        ),
        labelLarge = TextStyle(
            fontFamily = uiFontFamily,
            fontWeight = FontWeight.SemiBold,
            fontSize = 14.sp
        )
    )

    MaterialTheme(
        colorScheme = InkoraLightColorScheme,
        typography = typography,
        content = content
    )
}
