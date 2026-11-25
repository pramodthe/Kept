package app.kept.ui

import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Typography
import androidx.compose.material3.lightColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.Font
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontVariation
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.sp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.shadow
import androidx.compose.foundation.background
import androidx.compose.runtime.setValue
import androidx.compose.runtime.getValue
import androidx.compose.foundation.gestures.waitForUpOrCancellation
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.composed
import androidx.compose.ui.draw.drawBehind
import androidx.compose.foundation.border
import app.kept.R

/*
 * Kept's design system (v3): a light grey canvas (#F2F3F5), white cards with 28 dp corners and a soft shadow, ink
 * (#16181D) for text, pills and the current tab, one blue accent (#3D6BFF) for the assistant and links, and violet /
 * amber / mint / red for kinds of things. Inter throughout; large two-tone headlines. Light only.
 */
data class KeptTokens(
    val canvas: Color = Color(0xFFF2F3F5),       // light grey page
    val card: Color = Color(0xFFFFFFFF),         // white cards, 28 dp corners, soft shadow
    val text: Color = Color(0xFF16181D),
    val muted: Color = Color(0xFF6B7078),
    val faint: Color = Color(0xFFA0A4AB),
    val line: Color = Color(0xFFECEEF1),
    val fill: Color = Color(0xFFF2F3F5),         // tiles and chips inside white cards
    val fill2: Color = Color(0xFFE6E8EC),
    val theirs: Color = Color(0xFFFFFFFF),       // Kept's bubbles are white cards
    val mine: Color = Color(0xFF16181D),         // your bubbles are ink
    val ink: Color = Color(0xFF16181D),          // solid pills, current tab
    val inkLabel: Color = Color.White,
    val link: Color = Color(0xFF3D6BFF),         // the accent: assistant, links, focus
    val ok: Color = Color(0xFF1F9D55),
    val danger: Color = Color(0xFFE5484D),
    val dangerBg: Color = Color(0xFFFDECEC),
    val highlight: Color = Color(0xFFFFF1B8),    // the exact words of yours Kept relied on
    val violet: Color = Color(0xFF8B5CF6),
    val amber: Color = Color(0xFFF59E0B),
    val mint: Color = Color(0xFF10B981),
)

/** Corner radius for cards ("Apple-round"), and the soft card shadow. */
val CardRadius = androidx.compose.foundation.shape.RoundedCornerShape(28.dp)
fun Modifier.softCard(t: KeptTokens = KeptTokens()) = this
    .shadow(18.dp, CardRadius, ambientColor = Color(0x14000000), spotColor = Color(0x1A16181D))
    .clip(CardRadius).background(t.card)

/**
 * The quiet surface: lists, settings, places to go. Flat white with a hairline and smaller corners, so the one raised
 * card on a screen (today's numbers, the thing to act on) is where the eye lands.
 */
val FlatRadius = androidx.compose.foundation.shape.RoundedCornerShape(22.dp)
fun Modifier.flatCard(t: KeptTokens = KeptTokens()) = this
    .clip(FlatRadius).background(t.card).border(1.dp, t.line, FlatRadius)

/**
 * The mascot's fur as washes. Each part of Kept has its own colours, drawn soft across the top of its page, so the
 * colour tells you where you are; a Home tile carries the wash of the page it opens.
 */
object Fur {
    val sky = Color(0xFF5AA9F8); val blue = Color(0xFF3D6BFF); val violet = Color(0xFF8B5CF6)
    val pink = Color(0xFFF472B6); val mint = Color(0xFF10B981); val amber = Color(0xFFF59E0B)
    val home = listOf(blue, violet, pink)
    val notes = listOf(sky, blue)
    val documents = listOf(mint, sky)
    val health = listOf(mint, sky)
    val todos = listOf(amber, pink)
    val memory = listOf(violet, blue)
    val reflect = listOf(blue, violet, mint)
    val you = listOf(violet, pink)
    val privacy = listOf(mint, blue)
    val welcome = listOf(sky, violet, pink, mint)
}

/** The page's background: the canvas, with its colours washed soft across the top and fading down into it. */
fun Modifier.pageWash(t: KeptTokens, colors: List<Color>, strength: Float = 0.22f) = this.drawBehind {
    drawRect(t.canvas)
    val h = minOf(size.height, 380.dp.toPx())
    drawRect(androidx.compose.ui.graphics.Brush.linearGradient(colors.map { it.copy(alpha = strength) },
        start = androidx.compose.ui.geometry.Offset.Zero, end = androidx.compose.ui.geometry.Offset(size.width, h * 0.7f)),
        size = androidx.compose.ui.geometry.Size(size.width, h))
    drawRect(androidx.compose.ui.graphics.Brush.verticalGradient(listOf(t.canvas.copy(alpha = 0f), t.canvas), startY = h * 0.25f, endY = h),
        size = androidx.compose.ui.geometry.Size(size.width, h))
}

/** A card's wash in its area's colours: strongest at the top-left corner, almost gone at the bottom-right. */
fun Modifier.cardWash(colors: List<Color>, strength: Float = 0.16f) = this.background(androidx.compose.ui.graphics.Brush.linearGradient(
    colors.mapIndexed { i, c -> c.copy(alpha = strength * (1f - 0.55f * i / maxOf(1, colors.size - 1))) } + Color.Transparent))

/**
 * A card that answers your finger: it gives a little while pressed and springs back. Doesn't take the touch, so the
 * card's own tap (and the list's scroll) still work.
 */
fun Modifier.pressBounce() = this.composed {
    var pressed by androidx.compose.runtime.remember { androidx.compose.runtime.mutableStateOf(false) }
    val s by androidx.compose.animation.core.animateFloatAsState(if (pressed) 0.97f else 1f,
        androidx.compose.animation.core.spring(dampingRatio = 0.55f, stiffness = 600f), label = "press")
    this.graphicsLayer { scaleX = s; scaleY = s }.pointerInput(Unit) {
        awaitEachGesture {
            awaitFirstDown(requireUnconsumed = false); pressed = true
            waitForUpOrCancellation(); pressed = false
        }
    }
}

val LocalTokens = staticCompositionLocalOf { KeptTokens() }

/** Kept-specific marks used by older screens (kept for source compatibility). */
data class KeptInk(val highlighter: Color, val onHighlighter: Color, val margin: Color, val rule: Color)
val LocalKeptInk = staticCompositionLocalOf { KeptInk(Color(0xFFFFF0B3), Color(0xFF272727), Color(0xFFC22A3C), Color(0xFFEEEEF0)) }

private val T = KeptTokens()

private val Light = lightColorScheme(
    primary = T.ink, onPrimary = T.inkLabel,
    primaryContainer = Color(0xFFE6ECFF), onPrimaryContainer = T.text,
    secondary = Color(0xFF6F6F6F), onSecondary = Color.White,
    secondaryContainer = T.fill, onSecondaryContainer = T.text,
    tertiary = T.link, onTertiary = Color.White, tertiaryContainer = Color(0xFFE3F0FB), onTertiaryContainer = T.text,
    background = T.canvas, onBackground = T.text,
    surface = T.canvas, onSurface = T.text,
    surfaceVariant = T.fill, onSurfaceVariant = T.muted,
    surfaceContainerLowest = T.card, surfaceContainerLow = T.card,
    surfaceContainer = T.card, surfaceContainerHigh = T.fill, surfaceContainerHighest = T.fill2,
    outline = Color(0xFFD9D9DC), outlineVariant = T.line,
    error = T.danger, errorContainer = T.dangerBg, onErrorContainer = T.danger,
)

private fun inter(w: Int) = Font(R.font.inter, FontWeight(w), variationSettings = FontVariation.Settings(FontVariation.weight(w)))
val Inter = FontFamily(inter(400), inter(500), inter(600), inter(700))
/** Older screens refer to these names; everything is Inter now. */
val Literata = Inter
val Instrument = Inter

/** Type scale: 32/38 display, 26/32 and 22/28 headlines, 18/16/14 titles, 15/22 body, 14/20 secondary, 12/16 small. */
private val KeptType = Typography().let { t ->
    fun s(size: Int, line: Int, w: FontWeight = FontWeight.Normal, track: Double = 0.0) =
        TextStyle(fontFamily = Inter, fontWeight = w, fontSize = size.sp, lineHeight = line.sp, letterSpacing = (size * track).sp)
    t.copy(
        displayMedium = s(36, 42, FontWeight.Medium, -0.03),
        displaySmall = s(32, 38, FontWeight.Medium, -0.025),
        headlineMedium = s(26, 32, FontWeight.SemiBold, -0.02),
        headlineSmall = s(22, 28, FontWeight.SemiBold, -0.02),
        titleLarge = s(18, 24, FontWeight.SemiBold, -0.01),
        titleMedium = s(16, 22, FontWeight.SemiBold),
        titleSmall = s(14, 20, FontWeight.SemiBold),
        bodyLarge = s(15, 22),
        bodyMedium = s(14, 20),
        bodySmall = s(12, 16),
        labelLarge = s(14, 20, FontWeight.Medium),
        labelMedium = s(13, 16, FontWeight.Medium),
        labelSmall = s(11, 16, FontWeight.Medium),
    )
}

/** The user's own words (notes, quotes). */
val WordsStyle = TextStyle(fontFamily = Inter, fontWeight = FontWeight.Normal, fontSize = 15.sp, lineHeight = 22.sp)

@Composable
fun KeptTheme(content: @Composable () -> Unit) {
    androidx.compose.runtime.CompositionLocalProvider(LocalTokens provides T) {
        MaterialTheme(colorScheme = Light, typography = KeptType, content = content)
    }
}

/** Accent per fact type — used for type labels in note detail. */
fun factColor(type: String, dark: Boolean): Color = when (type) {
    "Event" -> Color(0xFF1473C8)
    "Decision" -> Color(0xFF8A6A00)
    "Commitment" -> Color(0xFFC22A3C)
    "Instruction" -> Color(0xFF6B4BA1)
    "Feeling" -> Color(0xFFA0407A)
    "Purchase" -> Color(0xFF1F9D55)
    else -> Color(0xFF6F6F6F)
}

val MonoSmall = TextStyle(fontFamily = FontFamily.Monospace, fontSize = 12.sp)
