package app.kept.ui

import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Typography
import androidx.compose.material3.darkColorScheme
import androidx.compose.material3.lightColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.sp

/** Warm "paper notebook" palette: quiet, private, readable. */
private val Light = lightColorScheme(
    primary = Color(0xFF3D5A4C), onPrimary = Color.White,
    primaryContainer = Color(0xFFD6E6DA), onPrimaryContainer = Color(0xFF14261C),
    secondary = Color(0xFF7A5C3E), secondaryContainer = Color(0xFFF1E2CF), onSecondaryContainer = Color(0xFF2E1F10),
    tertiary = Color(0xFF5B5F8F), tertiaryContainer = Color(0xFFE1E2FA),
    background = Color(0xFFFAF7F2), onBackground = Color(0xFF1E1C19),
    surface = Color(0xFFFAF7F2), onSurface = Color(0xFF1E1C19),
    surfaceVariant = Color(0xFFEFEAE2), onSurfaceVariant = Color(0xFF58534B),
    surfaceContainerLow = Color(0xFFF5F1EA), surfaceContainer = Color(0xFFF0EBE3), surfaceContainerHigh = Color(0xFFEAE4DB),
    outline = Color(0xFFB9B1A5), outlineVariant = Color(0xFFDCD5CA),
    error = Color(0xFFB3261E),
)

private val Dark = darkColorScheme(
    primary = Color(0xFF9FC9AE), onPrimary = Color(0xFF0B2016),
    primaryContainer = Color(0xFF284034), onPrimaryContainer = Color(0xFFCFE7D6),
    secondary = Color(0xFFDDBF9C), secondaryContainer = Color(0xFF4A3826), onSecondaryContainer = Color(0xFFF4E2CC),
    tertiary = Color(0xFFBEC1F2), tertiaryContainer = Color(0xFF3C3F6B),
    background = Color(0xFF151413), onBackground = Color(0xFFE9E4DC),
    surface = Color(0xFF151413), onSurface = Color(0xFFE9E4DC),
    surfaceVariant = Color(0xFF2B2926), onSurfaceVariant = Color(0xFFC4BDB2),
    surfaceContainerLow = Color(0xFF1B1A18), surfaceContainer = Color(0xFF211F1D), surfaceContainerHigh = Color(0xFF2A2825),
    outline = Color(0xFF7D766C), outlineVariant = Color(0xFF3F3B36),
)

private val Serif = FontFamily.Serif

private val KeptType = Typography().let { t ->
    t.copy(
        headlineMedium = t.headlineMedium.copy(fontFamily = Serif, fontWeight = FontWeight.SemiBold),
        headlineSmall = t.headlineSmall.copy(fontFamily = Serif, fontWeight = FontWeight.SemiBold),
        titleLarge = t.titleLarge.copy(fontFamily = Serif),
        bodyLarge = t.bodyLarge.copy(lineHeight = 26.sp),
    )
}

@Composable
fun KeptTheme(content: @Composable () -> Unit) {
    MaterialTheme(colorScheme = if (isSystemInDarkTheme()) Dark else Light, typography = KeptType, content = content)
}

/** Accent per fact type — used for evidence highlights and type labels. */
fun factColor(type: String, dark: Boolean): Color = when (type) {
    "Event" -> if (dark) Color(0xFF8FB8DE) else Color(0xFF2F6690)
    "Decision" -> if (dark) Color(0xFFE0B26A) else Color(0xFF9A6408)
    "Commitment" -> if (dark) Color(0xFFE38D8D) else Color(0xFFB23A48)
    "Instruction" -> if (dark) Color(0xFFB79BE0) else Color(0xFF6B4BA1)
    "Feeling" -> if (dark) Color(0xFFE59BC4) else Color(0xFFA0407A)
    "Purchase" -> if (dark) Color(0xFF9CCB8F) else Color(0xFF3F7D34)
    else -> if (dark) Color(0xFFB0AAA0) else Color(0xFF6A645B)
}

val MonoSmall = TextStyle(fontFamily = FontFamily.Monospace, fontSize = 12.sp)
