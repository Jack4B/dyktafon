package pl.jack4b.dyktafon.ui.deck

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.runtime.Composable
import androidx.compose.runtime.FloatState
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.withFrameNanos
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.drawWithCache
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.RoundRect
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.drawscope.clipPath
import androidx.compose.ui.graphics.drawscope.rotate
import androidx.compose.ui.graphics.drawscope.scale
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.drawText
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.rememberTextMeasurer
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Constraints
import androidx.compose.ui.unit.TextUnit
import androidx.compose.ui.unit.sp
import kotlin.math.sqrt
import pl.jack4b.dyktafon.ui.theme.Deck
import pl.jack4b.dyktafon.ui.theme.Fonts

// Kaseta w proporcjach prawdziwej, w układzie 340 × 216.
private const val W = 340f
private const val H = 216f
private val Shell = Color(0xFF1B1C1F)
private val Edge = Color(0xFF3A3D43)
private val Tape = Color(0xFF4A2C1D)
private val LeftHub = Offset(109f, 103f)
private val RightHub = Offset(231f, 103f)

/** Kąt szpul w stopniach. Klatki lecą tylko wtedy, gdy taśma naprawdę idzie i ekran jest włączony. */
@Composable
fun rememberReelAngle(running: Boolean, speed: Float = 1f): FloatState {
    val angle = remember { mutableFloatStateOf(0f) }
    val rate by rememberUpdatedState(speed)
    LaunchedEffect(running) {
        if (!running) return@LaunchedEffect
        var last = withFrameNanos { it }
        while (true) {
            withFrameNanos { now ->
                angle.floatValue = (angle.floatValue - (now - last) / 1e9f * 110f * rate) % 360f
                last = now
            }
        }
    }
    return angle
}

/**
 * @param progress ile taśmy przeszło na prawą szpulę, 0–1
 * @param angle czytany dopiero przy rysowaniu, więc obrót nie wywołuje rekompozycji
 */
@Composable
fun CassetteArt(
    title: String,
    colorIndex: Int,
    modifier: Modifier = Modifier,
    note: String = "",
    progress: () -> Float = { 0f },
    angle: () -> Float = { 0f },
) {
    val measurer = rememberTextMeasurer()
    val color = Deck.label(colorIndex)
    Box(modifier.aspectRatio(W / H).semantics { contentDescription = "Kaseta $title" }) {
        Canvas(
            Modifier.fillMaxSize().drawWithCache {
                val k = size.width / W
                fun unit(v: Float): TextUnit = (v * k / density / fontScale).sp
                val titleText = measurer.measure(
                    title, TextStyle(fontFamily = Fonts.Hand, fontSize = unit(23f), color = Deck.OnPaper),
                    overflow = TextOverflow.Ellipsis, maxLines = 1, constraints = Constraints(maxWidth = (238 * k).toInt()),
                )
                val sideText = measurer.measure(
                    "A", TextStyle(fontFamily = Fonts.Condensed, fontWeight = FontWeight.Bold, fontSize = unit(19f), color = Deck.Paper),
                )
                val noteText = measurer.measure(
                    note, TextStyle(fontFamily = Fonts.Body, fontWeight = FontWeight.SemiBold, fontSize = unit(12f), color = Deck.OnPaper),
                    maxLines = 1,
                )
                onDrawBehind {
                    scale(k, k, Offset.Zero) { shell(color) }
                    drawText(sideText, topLeft = Offset(43 * k - sideText.size.width / 2f, 39 * k - sideText.size.height / 2f))
                    drawText(titleText, topLeft = Offset(66 * k, 47 * k - titleText.size.height))
                    drawText(noteText, topLeft = Offset(306 * k - noteText.size.width, 53 * k))
                }
            },
        ) {
            val k = size.width / W
            scale(k, k, Offset.Zero) { reels(progress().coerceIn(0f, 1f), angle()) }
        }
    }
}

private fun DrawScope.shell(color: Color) {
    val r = CornerRadius(11f)
    drawRoundRect(Shell, size = Size(W, H), cornerRadius = r)
    drawRoundRect(Edge, Offset(1.5f, 1.5f), Size(W - 3, H - 3), CornerRadius(10f), Stroke(2f))
    for (x in listOf(12f, W - 12)) for (y in listOf(12f, H - 12)) {
        drawCircle(Edge, 4.5f, Offset(x, y))
        drawLine(Shell, Offset(x - 3, y), Offset(x + 3, y), 1.4f)
    }
    drawRoundRect(Deck.Paper, Offset(22f, 20f), Size(296f, 130f), CornerRadius(5f))
    drawRect(color, Offset(22f, 112f), Size(296f, 16f))
    drawRect(color, Offset(22f, 132f), Size(296f, 8f))
    drawRect(color, Offset(22f, 144f), Size(296f, 4f))
    drawRoundRect(Deck.OnPaper, Offset(32f, 28f), Size(22f, 22f), CornerRadius(2f))
    drawLine(Deck.OnPaper.copy(alpha = 0.35f), Offset(64f, 50f), Offset(306f, 50f), 1f)
    drawRoundRect(Shell, Offset(78f, 74f), Size(184f, 58f), CornerRadius(29f))
    val foot = Path().apply {
        moveTo(70f, 214f); lineTo(82f, 164f); lineTo(258f, 164f); lineTo(270f, 214f); close()
    }
    drawPath(foot, Edge.copy(alpha = 0.55f))
    drawPath(foot, Edge, style = Stroke(2f))
    for (x in listOf(100f, 240f)) drawCircle(Color.Black, 6f, Offset(x, 196f))
    for (x in listOf(128f, 201f)) drawRoundRect(Color.Black, Offset(x, 190f), Size(11f, 11f), CornerRadius(2f))
}

private val windowPath = Path().apply { addRoundRect(RoundRect(Rect(132f, 80f, 208f, 126f), CornerRadius(3f))) }
private val glare = Path().apply { moveTo(132f, 80f); lineTo(158f, 80f); lineTo(138f, 126f); lineTo(132f, 126f); close() }

private fun DrawScope.reels(progress: Float, angle: Float) {
    // Pole nawiniętej taśmy jest stałe, więc promienie zmieniają się jak w prawdziwej kasecie.
    fun radius(share: Float) = sqrt(22f * 22f + share * (58f * 58f - 22f * 22f))
    val left = radius(1 - progress)
    val right = radius(progress)
    drawPath(windowPath, Color(0xFF0A0A0A))
    clipPath(windowPath) {
        drawCircle(Tape, left, LeftHub)
        drawCircle(Tape, right, RightHub)
        drawPath(glare, Color.White.copy(alpha = 0.12f))
    }
    // Mniej taśmy na szpuli = szybszy obrót.
    hub(LeftHub, angle * 40f / left)
    hub(RightHub, angle * 40f / right)
}

private fun DrawScope.hub(center: Offset, angle: Float) {
    drawCircle(Color(0xFF0A0A0A), 18.3f, center)
    rotate(angle, center) {
        drawCircle(Deck.Paper, 15f, center)
        repeat(6) { i ->
            rotate(i * 60f, center) {
                drawRect(Color(0xFF0A0A0A), Offset(center.x - 2f, center.y - 15f), Size(4f, 6.3f))
            }
        }
    }
}
