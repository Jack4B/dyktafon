package pl.jack4b.dyktafon.ui.deck

import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.spring
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.interaction.collectIsPressedAsState
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxScope
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.RowScope
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.defaultMinSize
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Icon
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.runtime.withFrameNanos
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.graphics.lerp
import androidx.compose.ui.graphics.luminance
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import kotlin.math.abs
import kotlin.math.exp
import kotlin.math.min
import kotlin.math.sin
import pl.jack4b.dyktafon.ui.theme.Deck
import pl.jack4b.dyktafon.ui.theme.Type

// Styl „Jedna linia”. Cisza to płaska kreska z czerwoną kropką, dźwięk to ta sama kreska w ruchu.
// Ta sama linia jest listą nagrań, przewijaniem, spisem kaset i przyciskiem nagrywania.

/** Jeden słupek fali; wspólny kształt dla wszystkich linii w tym stylu. */
internal fun DrawScope.waveBar(x: Float, level: Float, color: Color, height: Float = size.height, middle: Float = size.height / 2) {
    val h = (level * height * 0.94f).coerceAtLeast(2.dp.toPx())
    drawLine(color, Offset(x, middle - h / 2), Offset(x, middle + h / 2), 2.6.dp.toPx(), StrokeCap.Round)
}

/** Odcień części, której jeszcze nie było. */
internal fun faded(color: Color) = lerp(Deck.Ground, color, if (Deck.Ground.luminance() < 0.5f) 0.48f else 0.36f)

/** Fala nagrania na całą szerokość. [done] to ułamek już odtworzony, null = całość w kolorze. */
@Composable
fun WaveLine(peaks: ByteArray, color: Color, modifier: Modifier = Modifier, done: () -> Float? = { null }) = Canvas(modifier.fillMaxWidth().height(56.dp)) {
    val pitch = 5.dp.toPx()
    val part = done()
    val rest = faded(color)
    val count = (size.width / pitch).toInt()
    if (peaks.isEmpty()) {
        drawLine(rest, Offset(0f, size.height / 2), Offset(size.width, size.height / 2), 2.dp.toPx())
        part?.let { drawLine(color, Offset(0f, size.height / 2), Offset(size.width * it, size.height / 2), 2.dp.toPx()) }
        return@Canvas
    }
    repeat(count) { i ->
        val level = (peaks[(i * peaks.size / count).coerceAtMost(peaks.lastIndex)].toInt() and 0xFF) / 255f
        waveBar((i + 0.5f) * pitch, level, if (part == null || i < part * count) color else rest)
    }
}

/** Linia złożona z odcinków: im dłuższa kaseta, tym dłuższy jej kawałek. */
@Composable
fun SegmentLine(parts: List<Pair<Long, Color>>, modifier: Modifier = Modifier) = Canvas(modifier.fillMaxWidth().height(7.dp)) {
    val total = parts.sumOf { it.first }
    val y = size.height / 2
    if (total <= 0) {
        drawLine(Deck.Outline, Offset(0f, y), Offset(size.width, y), 2.dp.toPx())
        return@Canvas
    }
    val gap = 3.dp.toPx()
    // Najkrótsza kaseta też musi być widoczna.
    val least = 8.dp.toPx()
    val room = size.width - gap * (parts.size - 1) - least * parts.size
    var x = 0f
    parts.forEach { (length, color) ->
        val w = if (room > 0) least + room * length / total else (size.width - gap * (parts.size - 1)) / parts.size
        drawRect(color, Offset(x, 0f), androidx.compose.ui.geometry.Size(w, size.height))
        x += w + gap
    }
}

/** Dół ekranu: linia ciszy z czerwoną kropką. Pod palcem linia zaczyna drżeć, bo zaraz będzie dźwięk. */
@Composable
fun RecordLine(label: String, onRecord: () -> Unit, modifier: Modifier = Modifier, left: @Composable BoxScope.() -> Unit, right: @Composable BoxScope.() -> Unit) {
    val haptic = LocalHapticFeedback.current
    val source = remember { MutableInteractionSource() }
    val pressed by source.collectIsPressedAsState()
    val press by animateFloatAsState(if (pressed) 1f else 0f, spring(dampingRatio = 0.55f, stiffness = 500f), label = "dot")
    Box(modifier.fillMaxWidth().background(Deck.Ground).navigationBarsPadding().height(128.dp)) {
        Canvas(Modifier.fillMaxSize()) {
            val y = 56.dp.toPx()
            val center = size.width / 2
            val reach = 96.dp.toPx()
            val ink = Deck.Ink
            if (press < 0.01f) {
                drawLine(ink, Offset(0f, y), Offset(size.width, y), 2.dp.toPx())
            } else {
                drawLine(ink, Offset(0f, y), Offset(center - reach, y), 2.dp.toPx())
                drawLine(ink, Offset(center + reach, y), Offset(size.width, y), 2.dp.toPx())
                val pitch = 5.dp.toPx()
                var x = center - reach + pitch / 2
                while (x < center + reach) {
                    val near = 1 - abs(x - center) / reach
                    waveBar(x, press * near * (0.35f + 0.65f * abs(sin(x * 0.21f))), ink, 64.dp.toPx(), y)
                    x += pitch
                }
            }
            drawCircle(Deck.Ground, (42 + 3 * press).dp.toPx(), Offset(center, y))
            drawCircle(Deck.Rec, (33 + 3 * press).dp.toPx(), Offset(center, y))
        }
        Box(
            Modifier.align(Alignment.TopCenter).padding(top = 12.dp).size(88.dp).clip(CircleShape)
                .clickable(source, null, role = Role.Button) {
                    haptic.performHapticFeedback(HapticFeedbackType.VirtualKey)
                    onRecord()
                }.semantics { contentDescription = label },
        )
        Box(Modifier.align(Alignment.BottomStart).padding(start = 12.dp, bottom = 8.dp).width(160.dp), content = left)
        Box(Modifier.align(Alignment.BottomEnd).padding(end = 12.dp, bottom = 8.dp).width(160.dp), Alignment.BottomEnd, content = right)
    }
}

/**
 * Nagranie w toku: fala wychodzi z czerwonej kropki i odpływa w lewo, przed kropką jest jeszcze cisza.
 * @param level głośność 0–1, czytana co klatkę
 */
@Composable
fun LiveLine(color: Color, level: () -> Float, running: Boolean, modifier: Modifier = Modifier) {
    val history = remember { FloatArray(160) }
    var head by remember { mutableIntStateOf(0) }
    var phase by remember { mutableFloatStateOf(0f) }
    var glow by remember { mutableFloatStateOf(0f) }
    val read by rememberUpdatedState(level)
    LaunchedEffect(running) {
        if (!running) return@LaunchedEffect
        var last = withFrameNanos { it }
        while (true) withFrameNanos { now ->
            val dt = ((now - last) / 1e9f).coerceAtMost(0.1f)
            last = now
            val goal = read().coerceIn(0f, 1f)
            glow += (goal - glow) * min(1f, dt * if (goal > glow) 24f else 9f)
            phase += dt * 14 // słupków na sekundę
            while (phase >= 1) {
                phase -= 1
                head++
                history[head % history.size] = glow
            }
        }
    }
    val rec = Deck.Rec
    val ink = Deck.Ink
    Canvas(modifier.fillMaxWidth()) {
        val pitch = 5.dp.toPx()
        val y = size.height / 2
        val dot = size.width * 0.74f
        val shown = min(head, min(history.size - 1, (dot / pitch).toInt() + 1))
        val from = dot - (shown + phase) * pitch
        if (from > 0) drawLine(ink, Offset(0f, y), Offset(from, y), 2.dp.toPx())
        drawLine(ink, Offset(dot, y), Offset(size.width, y), 2.dp.toPx())
        for (i in 0 until shown) {
            val x = dot - (i + phase) * pitch
            waveBar(x, history[(head - i) % history.size] * (1 - exp(-(i + 1f))), color)
        }
        drawCircle(rec.copy(alpha = 0.18f), (12 + 34 * glow).dp.toPx(), Offset(dot, y))
        drawCircle(rec, (11 + 5 * glow).dp.toPx(), Offset(dot, y))
    }
}

/** Przycisk paska: sam znak, bez tła. Główny jest ciemnym kołem, nagrywanie czerwoną kropką. */
@Composable
internal fun RowScope.PillKey(
    label: String, onClick: () -> Unit, modifier: Modifier, icon: ImageVector?, text: String?,
    look: KeyLook, held: Boolean, enabled: Boolean, weight: Float,
) {
    val haptic = LocalHapticFeedback.current
    val source = remember { MutableInteractionSource() }
    val pressed by source.collectIsPressedAsState()
    val scale by animateFloatAsState(if (pressed) 0.9f else 1f, spring(dampingRatio = 0.6f), label = "key")
    val dot = look == KeyLook.RECORD && text == null
    val main = look == KeyLook.MAIN
    val ink = if (main) Deck.OnFill else if (look == KeyLook.RECORD) Deck.Rec else Deck.Ink
    val tint = if (enabled) ink else ink.copy(alpha = 0.35f)
    Box(
        modifier.weight(weight).height(68.dp).clip(RoundedCornerShape(34.dp))
            .clickable(source, null, enabled, role = Role.Button) {
                haptic.performHapticFeedback(HapticFeedbackType.VirtualKey)
                onClick()
            }
            .semantics(mergeDescendants = true) { contentDescription = label },
        Alignment.Center,
    ) {
        if (dot) {
            Canvas(Modifier.size(60.dp)) { drawCircle(Deck.Rec, 19.dp.toPx() * scale) }
            return@Box
        }
        Row(
            (if (main && text == null) Modifier.size((64 * scale).dp) else if (main) Modifier.fillMaxWidth().height((56 * scale).dp) else Modifier)
                .then(if (main) Modifier.clip(RoundedCornerShape(32.dp)).background(if (enabled) Deck.Fill else Deck.Raised) else Modifier),
            Arrangement.Center, Alignment.CenterVertically,
        ) {
            if (icon != null) Icon(icon, null, Modifier.size(24.dp), tint)
            if (icon != null && text != null) Spacer(Modifier.width(8.dp))
            if (text != null) Text(text, Modifier.clearAndSetSemantics {}, color = tint, style = Type.Key, maxLines = 1)
        }
    }
}

/** Akcja w tekście: kolor zamiast ramki, ale pole dotyku pełnej wysokości. */
@Composable
fun TextAction(text: String, color: Color, onClick: () -> Unit, modifier: Modifier = Modifier, quiet: Boolean = false) = Box(
    modifier.defaultMinSize(minHeight = 48.dp).clip(RoundedCornerShape(24.dp)).clickable(role = Role.Button, onClick = onClick), Alignment.CenterStart,
) { Text(text, color = color, style = if (quiet) Type.Small.copy(fontWeight = FontWeight.Normal) else Type.Key) }

/** Kolor kasety jako kropka na linii. */
@Composable
fun Dot(colorIndex: Int, modifier: Modifier = Modifier) = Box(modifier.size(12.dp).clip(CircleShape).background(Deck.label(colorIndex)))

@Composable
internal fun ModernSpine(title: String, note: String, colorIndex: Int, modifier: Modifier, selected: Boolean) = Row(
    modifier.fillMaxWidth().background(if (selected) Deck.Panel else Color.Transparent).padding(horizontal = 24.dp, vertical = 13.dp),
    Arrangement.spacedBy(18.dp), Alignment.CenterVertically,
) {
    Dot(colorIndex)
    Column(Modifier.weight(1f)) {
        Text(title, color = Deck.Ink, style = Type.Hand, maxLines = 1, overflow = TextOverflow.Ellipsis)
        Text(note, color = Deck.Dim, style = Type.Small, maxLines = 1, overflow = TextOverflow.Ellipsis)
    }
}

/** Pudełko: nazwa i linia z odcinków w kolorach jego kaset. */
@Composable
fun BoxLine(title: String, note: String, parts: List<Pair<Long, Color>>, onClick: () -> Unit, modifier: Modifier = Modifier) = Column(
    modifier.fillMaxWidth().clickable(role = Role.Button, onClick = onClick).semantics(mergeDescendants = true) {}.padding(vertical = 14.dp),
) {
    Row(Modifier.fillMaxWidth().padding(horizontal = 24.dp), Arrangement.spacedBy(12.dp), Alignment.Bottom) {
        Text(title, Modifier.weight(1f).alignByBaseline(), color = Deck.Ink, style = Type.Title.copy(fontSize = 27.sp, lineHeight = 33.sp, letterSpacing = (-0.5).sp), maxLines = 1, overflow = TextOverflow.Ellipsis)
        Text(note, Modifier.alignByBaseline(), color = Deck.Dim, style = Type.Small, maxLines = 1)
    }
    Spacer(Modifier.height(10.dp))
    SegmentLine(parts)
}
