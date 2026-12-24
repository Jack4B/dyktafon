package pl.jack4b.dyktafon.ui.deck

import androidx.compose.animation.core.Spring
import androidx.compose.animation.core.animateDpAsState
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.spring
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.combinedClickable
import androidx.compose.foundation.gestures.detectHorizontalDragGestures
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.interaction.collectIsPressedAsState
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxScope
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.RowScope
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.defaultMinSize
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.selection.toggleable
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Icon
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.lerp
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.drawscope.rotate
import androidx.compose.ui.graphics.drawscope.scale
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.selected
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.drawText
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.rememberTextMeasurer
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import pl.jack4b.dyktafon.ui.theme.Deck
import pl.jack4b.dyktafon.ui.theme.Fonts
import pl.jack4b.dyktafon.ui.theme.Type

// --- wyświetlacz VFD

@Composable
fun Vfd(modifier: Modifier = Modifier, onClick: (() -> Unit)? = null, content: @Composable BoxScope.() -> Unit) = Box(
    modifier.fillMaxWidth()
        .then(
            if (Deck.modern) Modifier else Modifier.clip(RoundedCornerShape(6.dp)).background(Deck.Glass)
                .background(Brush.verticalGradient(0f to Color.Black, 0.25f to Color.Transparent))
                .border(1.dp, Deck.Line, RoundedCornerShape(6.dp)),
        )
        .then(if (onClick != null) Modifier.clickable(onClick = onClick) else Modifier)
        .padding(horizontal = if (Deck.modern) 8.dp else 16.dp, vertical = if (Deck.modern) 6.dp else 13.dp),
    content = content,
)

@Composable
fun VfdText(text: String, modifier: Modifier = Modifier, align: TextAlign = TextAlign.Start) =
    Text(text, modifier, color = if (Deck.modern) Deck.Ink else Deck.Vfd, style = Type.Display, textAlign = align)

/** Cyfry siedmiosegmentowe z ledwo widocznymi zgaszonymi segmentami, jak za szkłem magnetofonu. */
@Composable
fun Digits(text: String, heightDp: Int, modifier: Modifier = Modifier, color: Color = Deck.Ink) {
    if (Deck.modern) {
        Text(text, modifier, color = color, style = Type.clock(heightDp), maxLines = 1, softWrap = false)
        return
    }
    // Rozmiar w dp, nie sp: to element urządzenia, a nie tekst do czytania.
    val size = with(androidx.compose.ui.platform.LocalDensity.current) { heightDp.dp.toSp() }
    val style = TextStyle(fontFamily = Fonts.Segments, fontSize = size, lineHeight = size)
    Box(modifier.clearAndSetSemantics { contentDescription = text }) {
        Text(text.map { if (it.isDigit()) '8' else it }.joinToString(""), color = Deck.VfdOff, style = style, maxLines = 1, softWrap = false)
        Text(text, color = Deck.Vfd, style = style, maxLines = 1, softWrap = false)
    }
}

// --- wskaźnik wychyłowy

private const val VU_MIN = -44f
private const val VU_MAX = 0f

@Composable
fun VuMeter(label: String, level: () -> Float, modifier: Modifier = Modifier) {
    // Lekkie tłumienie sprężyny: wskazówka przeskakuje i wraca jak mechaniczna.
    val needle by animateFloatAsState(
        ((level() - VU_MIN) / (VU_MAX - VU_MIN)).coerceIn(0f, 1.05f),
        spring(dampingRatio = 0.62f, stiffness = Spring.StiffnessMediumLow), label = "vu",
    )
    val measurer = rememberTextMeasurer()
    val text = remember(label) {
        measurer.measure(label, TextStyle(fontFamily = Fonts.Condensed, fontWeight = FontWeight.Bold, fontSize = 15.sp, color = Color(0xFF15181C)))
    }
    Canvas(
        modifier.aspectRatio(160f / 92f).clip(RoundedCornerShape(6.dp))
            .clearAndSetSemantics { contentDescription = "Wskaźnik $label" },
    ) {
        drawRect(Brush.verticalGradient(listOf(Color(0xFFF1E4BF), Color(0xFFE0C88E))))
        val k = size.width / 160f
        scale(k, k, Offset.Zero) {
            val pivot = Offset(80f, 104f)
            drawArc(Color(0xFF15181C), 222f, 60f, false, Offset(6f, 30f), Size(148f, 148f), style = Stroke(1.5f))
            drawArc(Color(0xFFA8432E), 282f, 36f, false, Offset(6f, 30f), Size(148f, 148f), style = Stroke(3f))
            repeat(11) { i ->
                rotate(-48 + i * 9.6f, pivot) {
                    val red = i > 7
                    drawLine(
                        if (red) Color(0xFFA8432E) else Color(0xFF15181C),
                        Offset(80f, if (i % 2 == 0) 20f else 24f), Offset(80f, 30f), if (red) 3f else 1.8f,
                    )
                }
            }
            rotate(-48 + needle * 96f, pivot) { drawLine(Color(0xFFA8432E), Offset(80f, 100f), Offset(80f, 24f), 2.2f) }
            drawCircle(Color(0xFF15181C), 28f, Offset(80f, 110f))
        }
        drawText(text, topLeft = Offset((size.width - text.size.width) / 2, size.height * 0.56f))
    }
}

// --- klawisze

enum class KeyLook { METAL, MAIN, RECORD }

/** Klawisz kaseciaka: ma grubość, wciska się pod palcem i może zostać wciśnięty. */
@Composable
fun RowScope.PianoKey(
    label: String,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
    icon: ImageVector? = null,
    text: String? = null,
    look: KeyLook = KeyLook.METAL,
    held: Boolean = false,
    enabled: Boolean = true,
    weight: Float = 1f,
) {
    if (Deck.modern) return PillKey(label, onClick, modifier, icon, text, look, held, enabled, weight)
    val haptic = LocalHapticFeedback.current
    val source = remember { MutableInteractionSource() }
    val pressed by source.collectIsPressedAsState()
    val down by animateDpAsState(if (pressed || held) 7.dp else 0.dp, spring(stiffness = Spring.StiffnessHigh), label = "key")
    val rec = look == KeyLook.RECORD
    val face = if (rec) listOf(Color(0xFFD88470), Color(0xFFB95B45)) else listOf(Color(0xFFE8E2D5), Color(0xFFC6BFB0))
    val lip = if (rec) listOf(Color(0xFF6B2F22), Color(0xFF934534)) else listOf(Color(0xFF8E8778), Color(0xFFB1AA9B))
    val ink = if (rec) Deck.OnRec else Color(0xFF15181C)
    Column(
        modifier.weight(weight).height(76.dp).offset { IntOffset(0, down.roundToPx()) }
            .clip(RoundedCornerShape(bottomStart = 8.dp, bottomEnd = 8.dp))
            .clickable(source, null, enabled, role = Role.Button) {
                haptic.performHapticFeedback(HapticFeedbackType.VirtualKey)
                onClick()
            }
            .semantics(mergeDescendants = true) { contentDescription = label },
    ) {
        Row(
            Modifier.fillMaxWidth().weight(1f)
                .background(Brush.verticalGradient(face))
                .drawBehind { if (pressed || held) drawRect(Color.Black.copy(alpha = 0.16f)) },
            Arrangement.Center, Alignment.CenterVertically,
        ) {
            val tint = if (enabled) ink else ink.copy(alpha = 0.35f)
            if (icon != null) Icon(icon, null, Modifier.size(22.dp), tint)
            if (icon != null && text != null) Spacer(Modifier.width(7.dp))
            if (text != null) Text(text, Modifier.clearAndSetSemantics {}, color = tint, style = Type.Key, maxLines = 1)
        }
        Box(Modifier.fillMaxWidth().height(24.dp).background(Brush.verticalGradient(lip)))
    }
}

/** Listwa klawiszy na dole ekranu. */
@Composable
fun KeyBar(modifier: Modifier = Modifier, keys: @Composable RowScope.() -> Unit) = if (Deck.modern) Row(
    modifier.fillMaxWidth().background(Deck.Ground).navigationBarsPadding().padding(start = 16.dp, end = 16.dp, top = 6.dp, bottom = 14.dp),
    Arrangement.spacedBy(4.dp), Alignment.CenterVertically, keys,
) else Column(
    modifier.fillMaxWidth().background(Brush.verticalGradient(listOf(Color(0xFF2A2622), Color(0xFF110F0D))))
        .drawBehind { drawLine(Color(0xFF544D44), Offset.Zero, Offset(size.width, 0f), 1.dp.toPx()) },
) {
    Row(
        Modifier.fillMaxWidth().padding(horizontal = 12.dp).navigationBarsPadding().padding(bottom = 16.dp),
        Arrangement.spacedBy(5.dp), content = keys,
    )
}

/** Suwak z radełkowaną gałką zamiast typowego przełącznika. */
@Composable
fun SlideSwitch(checked: Boolean, modifier: Modifier = Modifier) {
    if (Deck.modern) {
        val at by animateDpAsState(if (checked) 28.dp else 4.dp, spring(dampingRatio = 0.7f), label = "switch")
        Box(modifier.size(58.dp, 34.dp).clip(RoundedCornerShape(17.dp)).background(if (checked) Deck.Vfd else Deck.Outline), Alignment.CenterStart) {
            Box(Modifier.offset { IntOffset(at.roundToPx(), 0) }.size(26.dp).clip(RoundedCornerShape(13.dp)).background(if (checked) Deck.OnVfd else Deck.Ground))
        }
        return
    }
    val x by animateDpAsState(if (checked) 31.dp else 3.dp, spring(stiffness = Spring.StiffnessMedium), label = "switch")
    Box(modifier.size(62.dp, 34.dp), Alignment.CenterStart) {
        Box(
            Modifier.fillMaxWidth().height(24.dp).clip(RoundedCornerShape(4.dp))
                .background(if (checked) Deck.Vfd else Color.Black).border(1.dp, Deck.Outline, RoundedCornerShape(4.dp)),
        )
        Canvas(Modifier.offset { IntOffset(x.roundToPx(), 0) }.size(28.dp, 32.dp).clip(RoundedCornerShape(4.dp))) {
            drawRect(Brush.verticalGradient(listOf(Color(0xFFE8E2D5), Color(0xFFB1AA9B))))
            var at = 5.dp.toPx()
            while (at < size.width - 4.dp.toPx()) {
                drawLine(Color(0xFF7F786A), Offset(at, 5.dp.toPx()), Offset(at, size.height - 5.dp.toPx()), 1.5.dp.toPx())
                at += 4.5.dp.toPx()
            }
        }
    }
}

@Composable
fun SwitchRow(title: String, hint: String, checked: Boolean, onChange: (Boolean) -> Unit, modifier: Modifier = Modifier) = Row(
    modifier.fillMaxWidth().toggleable(checked, role = Role.Switch, onValueChange = onChange).padding(vertical = 10.dp),
    Arrangement.spacedBy(14.dp), Alignment.CenterVertically,
) {
    Column(Modifier.weight(1f)) {
        Text(title, color = Deck.Ink, style = Type.Strong)
        Text(hint, color = Deck.Dim, style = Type.Small)
    }
    SlideSwitch(checked)
}

@Composable
fun FlatButton(
    text: String, onClick: () -> Unit, modifier: Modifier = Modifier, filled: Boolean = false,
    enabled: Boolean = true, color: Color = Deck.Ink, height: Dp = 48.dp, corner: Dp = if (Deck.modern) 27.dp else 5.dp,
) {
    val shape = RoundedCornerShape(corner)
    Box(
        modifier.defaultMinSize(minHeight = height).clip(shape)
            .then(if (filled) Modifier.background(if (enabled) color else Deck.Raised) else Modifier.border(if (Deck.modern) 1.dp else 1.5.dp, Deck.Outline, shape))
            .clickable(enabled = enabled, role = Role.Button, onClick = onClick).padding(horizontal = 12.dp, vertical = 8.dp),
        Alignment.Center,
    ) {
        Text(
            text, color = if (!enabled) Deck.Dim else if (filled) Deck.OnFill else color,
            style = Type.Strong, textAlign = TextAlign.Center,
        )
    }
}

@Composable
fun <T> Segmented(options: List<Pair<T, String>>, selected: T, onSelect: (T) -> Unit, modifier: Modifier = Modifier, onSheet: Boolean = false) = Row(
    modifier.fillMaxWidth().clip(RoundedCornerShape(if (Deck.modern) 26.dp else 6.dp)).background(if (onSheet) Deck.Ground else Deck.Panel).padding(4.dp), Arrangement.spacedBy(4.dp),
) {
    options.forEach { (value, label) ->
        val on = value == selected
        Box(
            Modifier.weight(1f).height(44.dp).clip(RoundedCornerShape(if (Deck.modern) 22.dp else 4.dp))
                .background(if (on) Deck.Fill else Color.Transparent)
                .clickable(role = Role.RadioButton) { onSelect(value) }
                .semantics { this.selected = on },
            Alignment.Center,
        ) { Text(label, color = if (on) Deck.OnFill else Deck.Ink, style = Type.Strong, maxLines = 1) }
    }
}

// --- półka

@OptIn(ExperimentalFoundationApi::class)
@Composable
fun Spine(
    title: String, note: String, colorIndex: Int, onClick: () -> Unit, modifier: Modifier = Modifier,
    selected: Boolean = false, onLongClick: (() -> Unit)? = null,
) {
    if (Deck.modern) {
        return ModernSpine(title, note, colorIndex, modifier.combinedClickable(onClick = onClick, onLongClick = onLongClick), selected)
    }
    val color = Deck.label(colorIndex)
    val out by animateDpAsState(if (selected) (-10).dp else 0.dp, label = "spine")
    Row(
        modifier.offset { IntOffset(out.roundToPx(), 0) }.fillMaxWidth().height(70.dp).clip(RoundedCornerShape(3.dp)).background(Deck.Paper)
            .combinedClickable(onClick = onClick, onLongClick = onLongClick),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Box(Modifier.width(52.dp).fillMaxHeight().background(color), Alignment.Center) {
            Text("A", Modifier.clearAndSetSemantics {}, color = Deck.onLabel(colorIndex), style = Type.Title.copy(fontSize = 25.sp))
        }
        Column(Modifier.weight(1f).padding(horizontal = 14.dp)) {
            Text(title, color = Deck.OnPaper, style = Type.Hand, maxLines = 1, overflow = TextOverflow.Ellipsis)
            Text(note, color = Deck.OnPaperDim, style = Type.Small, maxLines = 1, overflow = TextOverflow.Ellipsis)
        }
        listOf(14, 8, 4).forEach {
            Box(Modifier.width(it.dp).fillMaxHeight().background(color))
            Spacer(Modifier.width(3.dp))
        }
        Spacer(Modifier.width(9.dp))
    }
}

/** Pudełko, z którego wystają grzbiety kaset w ich prawdziwych kolorach. */
@Composable
fun BoxArt(title: String, note: String, colorIndex: Int, tapes: List<Int>, onClick: () -> Unit, modifier: Modifier = Modifier) = Column(
    modifier.clickable(role = Role.Button, onClick = onClick).semantics(mergeDescendants = true) {},
) {
    Canvas(Modifier.fillMaxWidth().height(34.dp).padding(horizontal = 8.dp)) {
        val slots = 9
        val gap = 2.dp.toPx()
        val w = (size.width - gap * (slots - 1)) / slots
        tapes.take(slots).forEachIndexed { i, c ->
            val top = if (i % 4 == 1) 4.dp.toPx() else 0f
            val x = i * (w + gap)
            drawRoundRect(Deck.Paper, Offset(x, top), Size(w, size.height - top + 8), CornerRadius(2.dp.toPx()))
            drawRect(Deck.label(c), Offset(x, top + 6.dp.toPx()), Size(w, size.height - top - 6.dp.toPx()))
        }
    }
    Box(
        Modifier.fillMaxWidth().clip(RoundedCornerShape(3.dp, 3.dp, 6.dp, 6.dp)).background(Deck.label(colorIndex))
            .drawBehind { drawRect(Color.White.copy(alpha = 0.35f), size = Size(size.width, 2.dp.toPx())) }
            .padding(horizontal = 11.dp, vertical = 12.dp),
    ) {
        Column(Modifier.fillMaxWidth().clip(RoundedCornerShape(2.dp)).background(Deck.Paper).padding(horizontal = 9.dp, vertical = 5.dp)) {
            Text(title, color = Deck.OnPaper, style = Type.Hand.copy(fontSize = 21.sp, lineHeight = 24.sp), maxLines = 1, overflow = TextOverflow.Ellipsis)
            Text(note, color = Deck.OnPaperDim, style = Type.Small.copy(fontSize = 13.sp), maxLines = 1, overflow = TextOverflow.Ellipsis)
        }
    }
}

// --- fala i taśma

/** Taśma całej kasety: fale kolejnych nagrań obok siebie. Dotknięcie przewija. */
@Composable
fun TapeStrip(
    parts: List<Pair<Long, ByteArray>>, positionMs: () -> Long, onSeek: (Long) -> Unit,
    marks: List<Long> = emptyList(), modifier: Modifier = Modifier,
    done: Color = Deck.Vfd, gap: Color = Deck.Glass,
) {
    val modern = Deck.modern
    // Podczas przeciągania fala idzie za palcem, a dźwięk przeskakuje dopiero po puszczeniu.
    var drag by remember { mutableStateOf<Float?>(null) }
    val seek by rememberUpdatedState(onSeek)
    val total = parts.sumOf { it.first }.coerceAtLeast(1)
    val todo = if (modern) faded(done) else lerp(gap, done, 0.36f)
    Canvas(
        modifier.fillMaxWidth().height(if (modern) 56.dp else 40.dp)
            .pointerInput(total) { detectTapGestures { seek((it.x / size.width * total).toLong()) } }
            .pointerInput(total) {
                detectHorizontalDragGestures(
                    onDragStart = { drag = it.x },
                    onDragEnd = { drag?.let { seek((it / size.width * total).toLong().coerceIn(0, total - 1)) }; drag = null },
                    onDragCancel = { drag = null },
                ) { change, dx ->
                    change.consume()
                    drag = ((drag ?: 0f) + dx).coerceIn(0f, size.width.toFloat())
                }
            }
            .semantics { contentDescription = "Taśma, dotknij albo przeciągnij, aby przewinąć" },
    ) {
        val bar = 3.dp.toPx()
        val pitch = 5.dp.toPx()
        val now = drag ?: (positionMs().toFloat() / total * size.width)
        val bounds = parts.runningFold(0L) { a, p -> a + p.first }
        var x = 0f
        var part = 0
        while (x + bar <= size.width) {
            val t = (x / size.width * total).toLong()
            while (part < parts.lastIndex && t >= bounds[part + 1]) part++
            val (length, peaks) = parts.getOrNull(part) ?: break
            val level = if (peaks.isEmpty()) 0.3f else {
                val i = ((t - bounds[part]).toFloat() / length.coerceAtLeast(1) * peaks.size).toInt().coerceIn(peaks.indices)
                (peaks[i].toInt() and 0xFF) / 255f
            }
            val color = if (x < now) done else todo
            if (modern) {
                waveBar(x + pitch / 2, level, color)
            } else {
                val h = (level * size.height * 0.9f).coerceAtLeast(3.dp.toPx())
                drawRect(color, Offset(x, (size.height - h) / 2), Size(bar, h))
            }
            x += pitch
        }
        bounds.drop(1).dropLast(1).forEach { b ->
            val at = b.toFloat() / total * size.width
            drawRect(gap, Offset(at - 2.5.dp.toPx(), 0f), Size(5.dp.toPx(), size.height))
            if (!modern) drawLine(done.copy(alpha = 0.7f), Offset(at, 4.dp.toPx()), Offset(at, size.height - 4.dp.toPx()), 1.dp.toPx())
        }
        marks.forEach { m ->
            val at = m.toFloat() / total * size.width
            val s = 5.dp.toPx()
            drawPath(Path().apply { moveTo(at - s, 0f); lineTo(at + s, 0f); lineTo(at, s * 1.4f); close() }, if (modern) Deck.Ink else Deck.Rec)
        }
        if (!modern) drawLine(Color.White, Offset(now, 0f), Offset(now, size.height), 2.dp.toPx())
    }
}

// --- nagłówek

@Composable
fun IconKey(icon: ImageVector, label: String, onClick: () -> Unit, modifier: Modifier = Modifier, tint: Color = Deck.Ink) = Box(
    modifier.size(48.dp).clip(RoundedCornerShape(24.dp)).clickable(role = Role.Button, onClick = onClick), Alignment.Center,
) { Icon(icon, label, Modifier.size(23.dp), tint) }

/** W nowym stylu tytuł leży pod przyciskami, duży i cienki. [compact] zostawia go w jednym rzędzie z nimi. */
@Composable
fun TopBar(
    title: String, onBack: (() -> Unit)? = null, hand: Boolean = false, modifier: Modifier = Modifier, tint: Color = Deck.Ink,
    compact: Boolean = false, actions: @Composable RowScope.() -> Unit = {},
) {
    val under = Deck.modern && !compact && onBack != null
    Column(modifier) {
        Row(
            Modifier.fillMaxWidth().statusBarsPadding().padding(start = if (onBack == null) 20.dp else 8.dp, end = 8.dp, top = 8.dp, bottom = if (under) 0.dp else 8.dp)
                .defaultMinSize(minHeight = 48.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            if (onBack != null) IconKey(Icons.Back, "Wstecz", onBack, tint = tint)
            if (under) Spacer(Modifier.weight(1f)) else Text(
                title, Modifier.weight(1f).padding(horizontal = 4.dp).semantics { heading() }, color = Deck.Ink,
                style = if (Deck.modern) Type.Hand else if (hand) Type.Hand.copy(fontSize = 28.sp, lineHeight = 31.sp) else Type.Title,
                maxLines = 1, overflow = TextOverflow.Ellipsis,
            )
            actions()
        }
        if (under && title.isNotEmpty()) BigTitle(title, Modifier.padding(horizontal = 24.dp, vertical = 10.dp))
    }
}

@Composable
fun BigTitle(text: String, modifier: Modifier = Modifier) =
    Text(text, modifier.semantics { heading() }, color = Deck.Ink, style = Type.Title, maxLines = 3, overflow = TextOverflow.Ellipsis)

@Composable
fun Screen(content: @Composable ColumnScope.() -> Unit) = Column(Modifier.fillMaxSize().background(Deck.Ground)) { content() }
