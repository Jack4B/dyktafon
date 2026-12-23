package pl.jack4b.dyktafon.ui.theme

import android.app.Activity
import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Typography
import androidx.compose.material3.darkColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.SideEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalView
import androidx.compose.ui.text.ExperimentalTextApi
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.Font
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontVariation
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.sp
import androidx.core.view.WindowCompat
import pl.jack4b.dyktafon.R
import pl.jack4b.dyktafon.data.Style

/** Barwy jednego stylu. Nazwy opisują rolę: `glass` i `accent` to w wieży szkło i świecenie wyświetlacza. */
data class Palette(
    val modern: Boolean,
    val light: Boolean,
    val ground: Color, val shelf: Color, val panel: Color, val raised: Color, val line: Color, val outline: Color,
    val ink: Color, val dim: Color,
    val glass: Color, val accent: Color, val accentSoft: Color, val onAccent: Color,
    val rec: Color, val onRec: Color,
    val paper: Color, val onPaper: Color, val onPaperDim: Color,
    /** Wybrane i główne przyciski. */
    val fill: Color, val onFill: Color, val onFillAccent: Color,
    val labels: List<Color>, val whiteOn: Set<Int>,
)

/** Wieża hi-fi: czarny front (na AMOLED-zie czerń nie świeci), wyświetlacz VFD, klawisze i wskaźniki z kaseciaka. */
val HifiPalette = Palette(
    modern = false, light = false,
    ground = Color(0xFF000000), shelf = Color(0xFF121315), panel = Color(0xFF1C1E21), raised = Color(0xFF303338),
    line = Color(0xFF2A2D31), outline = Color(0xFF5B6067), ink = Color(0xFFF0EEE8), dim = Color(0xFFA9ADB2),
    glass = Color(0xFF050B0A), accent = Color(0xFF7DF3DC), accentSoft = Color(0xFF12302B), onAccent = Color(0xFF04110E),
    rec = Color(0xFFFF4A2E), onRec = Color(0xFF1A0400),
    paper = Color(0xFFEFEDE6), onPaper = Color(0xFF17181A), onPaperDim = Color(0xFF4B4E52),
    fill = Color(0xFFEFEDE6), onFill = Color(0xFF17181A), onFillAccent = Color(0xFF9C2410),
    labels = listOf(
        Color(0xFFE4502B), Color(0xFFF0B429), Color(0xFF2F62D9), Color(0xFF1F9D8B),
        Color(0xFFC04A8C), Color(0xFF8CB43A), Color(0xFF7A5BD0), Color(0xFF9AA0A8),
    ),
    whiteOn = setOf(2, 4, 6),
)

private val modernLabels = listOf(
    Color(0xFFFF6A4A), Color(0xFFFFC83A), Color(0xFF3D5BFF), Color(0xFF14C4AC),
    Color(0xFFFF7AB8), Color(0xFF86DB4F), Color(0xFFA57BFF), Color(0xFFADB5C1),
)

val ModernLight = Palette(
    modern = true, light = true,
    ground = Color(0xFFFFFFFF), shelf = Color(0xFFFFFFFF), panel = Color(0xFFF1F2F5), raised = Color(0xFFE3E5EA),
    line = Color(0xFFE3E5EA), outline = Color(0xFF868D98), ink = Color(0xFF0B0C10), dim = Color(0xFF5A616B),
    glass = Color(0xFFF1F2F5), accent = Color(0xFF2B3BFF), accentSoft = Color(0xFFE2E5FF), onAccent = Color(0xFFFFFFFF),
    rec = Color(0xFFDF173B), onRec = Color(0xFFFFFFFF),
    paper = Color(0xFFF1F2F5), onPaper = Color(0xFF0B0C10), onPaperDim = Color(0xFF5A616B),
    fill = Color(0xFF0B0C10), onFill = Color(0xFFFFFFFF), onFillAccent = Color(0xFFA9B2FF),
    labels = modernLabels, whiteOn = setOf(2),
)

val ModernDark = ModernLight.copy(
    light = false,
    ground = Color(0xFF000000), shelf = Color(0xFF000000), panel = Color(0xFF16171B), raised = Color(0xFF26282E),
    line = Color(0xFF26282E), outline = Color(0xFF6D747F), ink = Color(0xFFF6F7F9), dim = Color(0xFFA2A9B4),
    glass = Color(0xFF16171B), accent = Color(0xFFA0AAFF), accentSoft = Color(0xFF252A52), onAccent = Color(0xFF080A20),
    rec = Color(0xFFFF5470), onRec = Color(0xFF1F0007),
    paper = Color(0xFF16171B), onPaper = Color(0xFFF6F7F9), onPaperDim = Color(0xFFA2A9B4),
    fill = Color(0xFFF6F7F9), onFill = Color(0xFF0B0C10), onFillAccent = Color(0xFF2B3BFF),
)

/** Bieżący styl. Stan migawkowy, więc zmiana przerysowuje także kod, który czyta kolory dopiero przy rysowaniu. */
object Deck {
    var palette by mutableStateOf(HifiPalette)
        internal set

    val modern get() = palette.modern
    val Ground get() = palette.ground
    val Shelf get() = palette.shelf
    val Panel get() = palette.panel
    val Raised get() = palette.raised
    val Line get() = palette.line
    val Outline get() = palette.outline
    val Ink get() = palette.ink
    val Dim get() = palette.dim
    val Glass get() = palette.glass
    val Vfd get() = palette.accent
    val VfdOff get() = palette.accentSoft
    val OnVfd get() = palette.onAccent
    val Rec get() = palette.rec
    val OnRec get() = palette.onRec
    val Amber = Color(0xFFF0B429)
    val Paper get() = palette.paper
    val OnPaper get() = palette.onPaper
    val OnPaperDim get() = palette.onPaperDim
    val Fill get() = palette.fill
    val OnFill get() = palette.onFill

    /** Kolory kaset i pudełek. */
    val Labels get() = palette.labels

    fun label(index: Int) = Labels[Math.floorMod(index, Labels.size)]

    /** Czytelny kolor liter na etykiecie. */
    fun onLabel(index: Int) = if (Math.floorMod(index, Labels.size) in palette.whiteOn) Color.White else Color(0xFF0C0D0E)
}

object Fonts {
    val Body = FontFamily(
        Font(R.font.barlow_regular, FontWeight.Normal),
        Font(R.font.barlow_medium, FontWeight.Medium),
        Font(R.font.barlow_semibold, FontWeight.SemiBold),
    )
    val Condensed = FontFamily(
        Font(R.font.barlow_condensed_semibold, FontWeight.SemiBold),
        Font(R.font.barlow_condensed_bold, FontWeight.Bold),
    )
    val Hand = FontFamily(Font(R.font.patrick_hand))
    val Display = FontFamily(Font(R.font.vt323))
    val Segments = FontFamily(Font(R.font.dseg7_bold))

    @OptIn(ExperimentalTextApi::class)
    val Modern = FontFamily(
        listOf(FontWeight.Light, FontWeight.Normal, FontWeight.Medium, FontWeight.SemiBold).map {
            Font(R.font.funnel_display, it, variationSettings = FontVariation.Settings(FontVariation.weight(it.weight)))
        },
    )
}

object Type {
    private fun modern(size: Int, line: Int, weight: FontWeight = FontWeight.Normal) =
        TextStyle(fontFamily = Fonts.Modern, fontWeight = weight, fontSize = size.sp, lineHeight = line.sp)

    private val hifiTitle = TextStyle(fontFamily = Fonts.Condensed, fontWeight = FontWeight.Bold, fontSize = 29.sp, lineHeight = 32.sp)
    private val hifiHand = TextStyle(fontFamily = Fonts.Hand, fontSize = 23.sp, lineHeight = 26.sp)
    private val hifiBody = TextStyle(fontFamily = Fonts.Body, fontSize = 17.sp, lineHeight = 25.sp)
    private val hifiStrong = TextStyle(fontFamily = Fonts.Body, fontWeight = FontWeight.SemiBold, fontSize = 16.sp, lineHeight = 21.sp)
    private val hifiSmall = TextStyle(fontFamily = Fonts.Body, fontSize = 14.sp, lineHeight = 18.sp)
    private val hifiDisplay = TextStyle(fontFamily = Fonts.Display, fontSize = 21.sp, lineHeight = 22.sp)
    private val hifiKey = TextStyle(fontFamily = Fonts.Condensed, fontWeight = FontWeight.Bold, fontSize = 20.sp, lineHeight = 22.sp)

    private val modernTitle = modern(30, 34, FontWeight.SemiBold)
    private val modernName = modern(21, 25, FontWeight.Medium)
    private val modernBody = modern(17, 26)
    private val modernStrong = modern(16, 21, FontWeight.Medium)
    private val modernSmall = modern(14, 19)

    val Title get() = if (Deck.modern) modernTitle else hifiTitle
    val Hand get() = if (Deck.modern) modernName else hifiHand
    val Body get() = if (Deck.modern) modernBody else hifiBody
    val Strong get() = if (Deck.modern) modernStrong else hifiStrong
    val Small get() = if (Deck.modern) modernSmall else hifiSmall
    val Display get() = if (Deck.modern) modernStrong else hifiDisplay
    val Key get() = if (Deck.modern) modernStrong else hifiKey

    /** Duży licznik w nowym stylu; równe szerokości cyfr, żeby nic nie skakało. */
    fun clock(size: Int) = modern(size, size, FontWeight.Medium).copy(fontFeatureSettings = "tnum", letterSpacing = (-size / 40f).sp)
}

fun paletteOf(style: Style, dark: Boolean) = when {
    style == Style.HIFI -> HifiPalette
    dark -> ModernDark
    else -> ModernLight
}

@Composable
fun DyktafonTheme(style: Style, content: @Composable () -> Unit) {
    val palette = paletteOf(style, isSystemInDarkTheme())
    // Zapis przed pierwszym odczytem w tej kompozycji, więc nie ma klatki w starym stylu.
    if (Deck.palette != palette) Deck.palette = palette
    val view = LocalView.current
    SideEffect {
        (view.context as? Activity)?.window?.let {
            WindowCompat.getInsetsController(it, view).apply {
                isAppearanceLightStatusBars = palette.light
                isAppearanceLightNavigationBars = palette.light
            }
        }
    }
    MaterialTheme(
        colorScheme = darkColorScheme(
            primary = palette.accent, onPrimary = palette.onAccent,
            secondary = palette.fill, onSecondary = palette.onFill,
            background = palette.ground, onBackground = palette.ink,
            surface = palette.panel, onSurface = palette.ink, onSurfaceVariant = palette.dim,
            surfaceContainer = palette.panel, surfaceContainerHigh = palette.panel, surfaceContainerHighest = palette.raised,
            surfaceContainerLow = palette.panel, primaryContainer = palette.accentSoft, onPrimaryContainer = palette.accent,
            secondaryContainer = palette.accentSoft, onSecondaryContainer = palette.accent,
            tertiaryContainer = palette.accentSoft, onTertiaryContainer = palette.accent,
            outline = palette.outline, outlineVariant = palette.line,
            error = palette.rec, onError = palette.onRec,
        ),
        typography = Typography().run {
            copy(
                bodyLarge = Type.Body, bodyMedium = Type.Small.copy(fontSize = 15.sp, lineHeight = 21.sp), bodySmall = Type.Small,
                titleLarge = Type.Title, headlineSmall = Type.Title.copy(fontSize = 25.sp),
                labelLarge = Type.Strong, labelMedium = Type.Small, labelSmall = Type.Small,
            )
        },
        content = content,
    )
}
