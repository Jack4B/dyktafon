package pl.jack4b.dyktafon.ui.theme

import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Typography
import androidx.compose.material3.darkColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.Font
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.sp
import pl.jack4b.dyktafon.R

/** Wieża hi-fi: czarny front (na AMOLED-zie czerń nie świeci), wyświetlacz VFD, klawisze i wskaźniki z kaseciaka. */
object Deck {
    val Ground = Color(0xFF000000)
    val Shelf = Color(0xFF121315)
    val Panel = Color(0xFF1C1E21)
    val Raised = Color(0xFF303338)
    val Line = Color(0xFF2A2D31)
    val Outline = Color(0xFF5B6067)
    val Ink = Color(0xFFF0EEE8)
    val Dim = Color(0xFFA9ADB2)

    val Glass = Color(0xFF050B0A)
    val Vfd = Color(0xFF7DF3DC)
    val VfdOff = Color(0xFF12302B)
    val OnVfd = Color(0xFF04110E)

    val Rec = Color(0xFFFF4A2E)
    val OnRec = Color(0xFF1A0400)
    val Amber = Color(0xFFF0B429)

    val Paper = Color(0xFFEFEDE6)
    val OnPaper = Color(0xFF17181A)
    val OnPaperDim = Color(0xFF4B4E52)

    /** Kolory kaset i pudełek. */
    val Labels = listOf(
        Color(0xFFE4502B), Color(0xFFF0B429), Color(0xFF2F62D9), Color(0xFF1F9D8B),
        Color(0xFFC04A8C), Color(0xFF8CB43A), Color(0xFF7A5BD0), Color(0xFF9AA0A8),
    )

    fun label(index: Int) = Labels[Math.floorMod(index, Labels.size)]

    /** Czytelny kolor liter na etykiecie. */
    fun onLabel(index: Int) = if (Math.floorMod(index, Labels.size) in setOf(2, 4, 6)) Color.White else Color(0xFF0C0D0E)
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
}

object Type {
    val Title = TextStyle(fontFamily = Fonts.Condensed, fontWeight = FontWeight.Bold, fontSize = 29.sp, lineHeight = 32.sp)
    val Hand = TextStyle(fontFamily = Fonts.Hand, fontSize = 23.sp, lineHeight = 26.sp)
    val Body = TextStyle(fontFamily = Fonts.Body, fontSize = 17.sp, lineHeight = 25.sp)
    val Strong = TextStyle(fontFamily = Fonts.Body, fontWeight = FontWeight.SemiBold, fontSize = 16.sp, lineHeight = 21.sp)
    val Small = TextStyle(fontFamily = Fonts.Body, fontSize = 14.sp, lineHeight = 18.sp)
    val Display = TextStyle(fontFamily = Fonts.Display, fontSize = 21.sp, lineHeight = 22.sp)
    val Key = TextStyle(fontFamily = Fonts.Condensed, fontWeight = FontWeight.Bold, fontSize = 20.sp, lineHeight = 22.sp)
}

@Composable
fun DyktafonTheme(content: @Composable () -> Unit) = MaterialTheme(
    colorScheme = darkColorScheme(
        primary = Deck.Vfd, onPrimary = Deck.OnVfd,
        secondary = Deck.Paper, onSecondary = Deck.OnPaper,
        background = Deck.Ground, onBackground = Deck.Ink,
        surface = Deck.Panel, onSurface = Deck.Ink, onSurfaceVariant = Deck.Dim,
        surfaceContainer = Deck.Panel, surfaceContainerHigh = Deck.Panel, surfaceContainerHighest = Deck.Raised,
        surfaceContainerLow = Deck.Panel, primaryContainer = Deck.VfdOff, onPrimaryContainer = Deck.Vfd,
        secondaryContainer = Deck.VfdOff, onSecondaryContainer = Deck.Vfd,
        outline = Deck.Outline, outlineVariant = Deck.Line,
        error = Deck.Rec, onError = Deck.OnRec,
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
