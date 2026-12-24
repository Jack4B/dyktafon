package pl.jack4b.dyktafon.ui.theme

import android.app.Activity
import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.material3.ColorScheme
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Typography
import androidx.compose.material3.darkColorScheme
import androidx.compose.material3.dynamicDarkColorScheme
import androidx.compose.material3.dynamicLightColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.SideEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.lerp
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.platform.LocalContext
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

/** Wieża hi-fi w barwach starego katalogu: pożółkły papier, ciepła czerń, kolory wypłowiałe od słońca. */
val HifiPalette = Palette(
    modern = false, light = false,
    ground = Color(0xFF000000), shelf = Color(0xFF141210), panel = Color(0xFF201D1A), raised = Color(0xFF36312B),
    line = Color(0xFF2F2A25), outline = Color(0xFF6C655A), ink = Color(0xFFE9E2D3), dim = Color(0xFFADA594),
    glass = Color(0xFF080B09), accent = Color(0xFFA3CDBB), accentSoft = Color(0xFF1F2F29), onAccent = Color(0xFF0B120F),
    rec = Color(0xFFD0705A), onRec = Color(0xFF180602),
    paper = Color(0xFFE2D9C3), onPaper = Color(0xFF211C16), onPaperDim = Color(0xFF574E42),
    fill = Color(0xFFE2D9C3), onFill = Color(0xFF211C16), onFillAccent = Color(0xFF84391F),
    labels = listOf(
        Color(0xFFBE6F55), Color(0xFFCBA65A), Color(0xFF53708C), Color(0xFF6E9A8D),
        Color(0xFFB57C88), Color(0xFF959C68), Color(0xFF746A8E), Color(0xFFA39C8E),
    ),
    whiteOn = setOf(2, 6),
)

/** „Jedna linia”: chłodny papier, atrament i kolor tylko tam, gdzie jest dźwięk. */
val ModernLight = Palette(
    modern = true, light = true,
    ground = Color(0xFFF1F4F6), shelf = Color(0xFFF1F4F6), panel = Color(0xFFE5EBEE), raised = Color(0xFFD5DEE3),
    line = Color(0xFFD5DEE3), outline = Color(0xFF7A8691), ink = Color(0xFF0D1218), dim = Color(0xFF56606B),
    glass = Color(0xFFF1F4F6), accent = Color(0xFF2742D9), accentSoft = Color(0xFFDCE2FA), onAccent = Color(0xFFFFFFFF),
    rec = Color(0xFFD9230F), onRec = Color(0xFFFFFFFF),
    paper = Color(0xFFF1F4F6), onPaper = Color(0xFF0D1218), onPaperDim = Color(0xFF56606B),
    fill = Color(0xFF0D1218), onFill = Color(0xFFFFFFFF), onFillAccent = Color(0xFFA9B8FF),
    labels = listOf(
        Color(0xFFB8410B), Color(0xFF8A5D00), Color(0xFF2742D9), Color(0xFF00796B),
        Color(0xFFA3195B), Color(0xFF3F7510), Color(0xFF6A3CC2), Color(0xFF56636E),
    ),
    whiteOn = (0..7).toSet(),
)

val ModernDark = ModernLight.copy(
    light = false,
    ground = Color(0xFF000000), shelf = Color(0xFF000000), panel = Color(0xFF15191D), raised = Color(0xFF283037),
    line = Color(0xFF283037), outline = Color(0xFF6E7A85), ink = Color(0xFFEEF2F5), dim = Color(0xFF9DA8B2),
    glass = Color(0xFF000000), accent = Color(0xFF9CABFF), accentSoft = Color(0xFF1E2750), onAccent = Color(0xFF080D26),
    rec = Color(0xFFFF4B35), onRec = Color(0xFF1C0400),
    paper = Color(0xFF000000), onPaper = Color(0xFFEEF2F5), onPaperDim = Color(0xFF9DA8B2),
    fill = Color(0xFFEEF2F5), onFill = Color(0xFF0D1218), onFillAccent = Color(0xFF2742D9),
    labels = listOf(
        Color(0xFFFF9A6B), Color(0xFFE3B94A), Color(0xFF93A5FF), Color(0xFF4FCBB6),
        Color(0xFFFF8ABA), Color(0xFF9AD266), Color(0xFFBCA0FF), Color(0xFFA9B4BE),
    ),
    whiteOn = emptySet(),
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
        listOf(FontWeight.ExtraLight, FontWeight.Light, FontWeight.Normal, FontWeight.Medium).map {
            Font(R.font.geologica, it, variationSettings = FontVariation.Settings(FontVariation.weight(it.weight)))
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

    private val modernTitle = modern(36, 41, FontWeight.ExtraLight).copy(letterSpacing = (-1.1).sp)
    private val modernName = modern(20, 25)
    private val modernBody = modern(17, 28, FontWeight.Light)
    private val modernStrong = modern(16, 21)
    private val modernSmall = modern(14, 19, FontWeight.Light)
    private val modernKey = modern(16, 21, FontWeight.Medium)

    /** Tytuł ekranu startowego. */
    val Huge = modern(46, 52, FontWeight.ExtraLight).copy(letterSpacing = (-1.6).sp)

    val Title get() = if (Deck.modern) modernTitle else hifiTitle
    val Hand get() = if (Deck.modern) modernName else hifiHand
    val Body get() = if (Deck.modern) modernBody else hifiBody
    val Strong get() = if (Deck.modern) modernStrong else hifiStrong
    val Small get() = if (Deck.modern) modernSmall else hifiSmall
    val Display get() = if (Deck.modern) modernStrong else hifiDisplay
    val Key get() = if (Deck.modern) modernKey else hifiKey

    /** Duży licznik w nowym stylu; równe szerokości cyfr, żeby nic nie skakało. */
    fun clock(size: Int) = modern(size, size, FontWeight.ExtraLight).copy(fontFeatureSettings = "tnum", letterSpacing = (-size / 28f).sp)
}

fun paletteOf(style: Style, dark: Boolean) = when {
    style == Style.HIFI -> HifiPalette
    dark -> ModernDark
    else -> ModernLight
}

/** Barwy stylu, w razie potrzeby przestrojone do tapety. Kolory pudełek zostają, bo po nich poznaje się zawartość. */
@Composable
fun rememberPalette(style: Style, system: Boolean): Palette {
    val dark = isSystemInDarkTheme()
    val base = paletteOf(style, dark)
    if (!system) return base
    val context = LocalContext.current
    // Zmiana tapety odtwarza aktywność, więc wystarczy zależność od konfiguracji.
    return remember(style, dark, LocalConfiguration.current) {
        if (style == Style.HIFI) base.tinted(dynamicDarkColorScheme(context))
        else base.recolored(if (dark) dynamicDarkColorScheme(context) else dynamicLightColorScheme(context))
    }
}

/** W wieży zmienia się tylko światło wyświetlacza. */
internal fun Palette.tinted(c: ColorScheme) = copy(accent = c.primary, accentSoft = lerp(glass, c.primary, 0.18f), onAccent = c.onPrimary)

internal fun Palette.recolored(c: ColorScheme) = copy(
    // Ciemne tło zostaje czarne: na AMOLED-zie nie świeci.
    ground = if (light) c.surface else ground, shelf = if (light) c.surface else shelf,
    glass = if (light) c.surface else ground, paper = if (light) c.surface else ground,
    panel = c.surfaceContainerHigh, raised = c.surfaceContainerHighest, line = c.outlineVariant, outline = c.outline,
    ink = c.onSurface, dim = c.onSurfaceVariant,
    accent = c.primary, accentSoft = c.primaryContainer, onAccent = c.onPrimary,
    onPaper = c.onSurface, onPaperDim = c.onSurfaceVariant,
    fill = c.primary, onFill = c.onPrimary, onFillAccent = c.inversePrimary,
)

@Composable
fun DyktafonTheme(style: Style, systemColors: Boolean = false, content: @Composable () -> Unit) {
    val palette = rememberPalette(style, systemColors)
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
                titleLarge = Type.Title, headlineSmall = Type.Title.copy(fontSize = 25.sp, letterSpacing = 0.sp, fontWeight = if (palette.modern) FontWeight.Light else FontWeight.Bold),
                labelLarge = Type.Strong, labelMedium = Type.Small, labelSmall = Type.Small,
            )
        },
        content = content,
    )
}
