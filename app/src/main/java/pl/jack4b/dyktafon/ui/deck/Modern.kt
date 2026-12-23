package pl.jack4b.dyktafon.ui.deck

import android.graphics.RuntimeShader
import android.os.Build
import androidx.annotation.RequiresApi
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.interaction.collectIsPressedAsState
import androidx.compose.animation.core.animateDpAsState
import androidx.compose.animation.core.spring
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.RowScope
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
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
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.withFrameNanos
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.ShaderBrush
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.toArgb
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import kotlin.math.min
import pl.jack4b.dyktafon.ui.theme.Deck
import pl.jack4b.dyktafon.ui.theme.Type

/** Przycisk paska: koło, które pod palcem robi się bardziej kwadratowe. */
@Composable
internal fun RowScope.PillKey(
    label: String, onClick: () -> Unit, modifier: Modifier, icon: ImageVector?, text: String?,
    look: KeyLook, held: Boolean, enabled: Boolean, weight: Float,
) {
    val haptic = LocalHapticFeedback.current
    val source = remember { MutableInteractionSource() }
    val pressed by source.collectIsPressedAsState()
    val corner by animateDpAsState(if (pressed) 16.dp else 30.dp, spring(dampingRatio = 0.6f), label = "corner")
    val fill = when {
        look == KeyLook.RECORD -> Deck.Rec
        look == KeyLook.MAIN || held -> Deck.Fill
        else -> Color.Transparent
    }
    val ink = when {
        look == KeyLook.RECORD -> Deck.OnRec
        look == KeyLook.MAIN || held -> Deck.OnFill
        else -> Deck.Ink
    }
    Row(
        modifier.weight(weight).height(60.dp).clip(RoundedCornerShape(corner)).background(fill)
            .clickable(source, null, enabled, role = Role.Button) {
                haptic.performHapticFeedback(HapticFeedbackType.VirtualKey)
                onClick()
            }
            .semantics(mergeDescendants = true) { contentDescription = label },
        Arrangement.Center, Alignment.CenterVertically,
    ) {
        val tint = if (enabled) ink else ink.copy(alpha = 0.35f)
        if (icon != null) Icon(icon, null, Modifier.size(24.dp), tint)
        if (icon != null && text != null) Spacer(Modifier.width(8.dp))
        if (text != null) Text(text, Modifier.clearAndSetSemantics {}, color = tint, style = Type.Key, maxLines = 1)
    }
}

/** Kaseta na liście: kwadrat w jej kolorze z falą zamiast grzbietu. */
@Composable
internal fun ModernSpine(title: String, note: String, colorIndex: Int, modifier: Modifier, selected: Boolean) = Row(
    modifier.fillMaxWidth().height(78.dp).clip(RoundedCornerShape(24.dp)).background(if (selected) Deck.Raised else Deck.Panel).padding(horizontal = 12.dp),
    Arrangement.spacedBy(14.dp), Alignment.CenterVertically,
) {
    WaveBadge(title.hashCode(), colorIndex, Modifier.size(54.dp))
    Column(Modifier.weight(1f)) {
        Text(title, color = Deck.Ink, style = Type.Hand.copy(fontSize = 19.sp, lineHeight = 23.sp), maxLines = 1, overflow = TextOverflow.Ellipsis)
        Text(note, color = Deck.Dim, style = Type.Small, maxLines = 1, overflow = TextOverflow.Ellipsis)
    }
}

/** Pięć słupków o wysokościach zależnych od nazwy: każda kaseta ma własny, stały znak. */
@Composable
internal fun WaveBadge(seed: Int, colorIndex: Int, modifier: Modifier = Modifier) {
    val color = Deck.label(colorIndex)
    val ink = Deck.onLabel(colorIndex)
    Canvas(modifier.clip(RoundedCornerShape(17.dp)).background(color)) {
        val w = size.width / 13f
        repeat(5) { i ->
            val h = size.height * (0.2f + 0.36f * ((seed ushr (i * 5)) and 31) / 31f)
            val x = size.width / 2 + (i - 2) * w * 1.9f
            drawLine(ink, Offset(x, (size.height - h) / 2), Offset(x, (size.height + h) / 2), w, androidx.compose.ui.graphics.StrokeCap.Round)
        }
    }
}

@Composable
internal fun ModernBox(title: String, note: String, colorIndex: Int, tapes: List<Int>, onClick: () -> Unit, modifier: Modifier) {
    val ink = Deck.onLabel(colorIndex)
    val source = remember { MutableInteractionSource() }
    val pressed by source.collectIsPressedAsState()
    val corner by animateDpAsState(if (pressed) 44.dp else 30.dp, spring(dampingRatio = 0.6f), label = "corner")
    Column(
        modifier.fillMaxWidth().height(156.dp).clip(RoundedCornerShape(corner)).background(Deck.label(colorIndex))
            .clickable(source, null, role = Role.Button, onClick = onClick).semantics(mergeDescendants = true) {}.padding(16.dp),
        Arrangement.SpaceBetween,
    ) {
        // Kasety w środku jako nachodzące na siebie krążki w swoich kolorach.
        Row(horizontalArrangement = Arrangement.spacedBy((-9).dp)) {
            tapes.take(6).forEach { c ->
                Box(Modifier.size(28.dp).clip(CircleShape).background(Deck.label(c)).border(2.dp, ink, CircleShape))
            }
        }
        Column {
            Text(title, color = ink, style = Type.Hand, maxLines = 2, overflow = TextOverflow.Ellipsis)
            Text(note, color = ink, style = Type.Small, maxLines = 1, overflow = TextOverflow.Ellipsis)
        }
    }
}

/**
 * Płynna kula reagująca na głos. Liczy ją karta graficzna: jeden shader na klatkę, bez pracy procesora.
 * @param level głośność 0–1, czytana dopiero przy rysowaniu
 */
@Composable
fun VoiceOrb(color: Color, level: () -> Float, running: Boolean, modifier: Modifier = Modifier) {
    val time = remember { mutableFloatStateOf(0f) }
    val smooth = remember { mutableFloatStateOf(0f) }
    val target by rememberUpdatedState(level)
    LaunchedEffect(running) {
        if (!running) return@LaunchedEffect
        var last = withFrameNanos { it }
        while (true) {
            withFrameNanos { now ->
                val dt = ((now - last) / 1e9f).coerceAtMost(0.1f)
                last = now
                val goal = target().coerceIn(0f, 1f)
                // Szybko rośnie, wolno opada, jak oddech.
                smooth.floatValue += (goal - smooth.floatValue) * min(1f, dt * if (goal > smooth.floatValue) 14f else 4f)
                time.floatValue += dt * (0.5f + smooth.floatValue)
            }
        }
    }
    if (Build.VERSION.SDK_INT >= 33) {
        ShaderOrb(color, time::floatValue, smooth::floatValue, modifier)
    } else {
        Canvas(modifier.graphicsLayer {}) {
            val r = size.minDimension * (0.36f + 0.03f * smooth.floatValue)
            drawCircle(color.copy(alpha = 0.18f), r * (1.15f + 0.3f * smooth.floatValue))
            drawCircle(color.copy(alpha = 0.4f), r * (1.07f + 0.15f * smooth.floatValue))
            drawCircle(color, r)
        }
    }
}

@RequiresApi(33)
@Composable
private fun ShaderOrb(color: Color, time: () -> Float, level: () -> Float, modifier: Modifier) {
    val shader = remember { RuntimeShader(ORB) }
    val brush = remember(shader) { ShaderBrush(shader) }
    Canvas(modifier) {
        shader.setFloatUniform("size", size.width, size.height)
        shader.setFloatUniform("time", time())
        shader.setFloatUniform("level", level())
        shader.setColorUniform("tint", color.toArgb())
        drawRect(brush)
    }
}

private const val ORB = """
uniform float2 size;
uniform float time;
uniform float level;
layout(color) uniform half4 tint;

float hash(float3 p) { p = fract(p * 0.3183099 + 0.1); p *= 17.0; return fract(p.x * p.y * p.z * (p.x + p.y + p.z)); }
float noise(float3 x) {
    float3 i = floor(x); float3 f = fract(x); f = f * f * (3.0 - 2.0 * f);
    return mix(mix(mix(hash(i), hash(i + float3(1,0,0)), f.x), mix(hash(i + float3(0,1,0)), hash(i + float3(1,1,0)), f.x), f.y),
               mix(mix(hash(i + float3(0,0,1)), hash(i + float3(1,0,1)), f.x), mix(hash(i + float3(0,1,1)), hash(i + float3(1,1,1)), f.x), f.y), f.z);
}
float edge(float2 dir, float shift) { return noise(float3(dir * 1.6, time * 0.6 + shift)) - 0.5; }

half4 main(float2 xy) {
    float side = min(size.x, size.y);
    float2 p = (xy - 0.5 * size) / side;
    float r = length(p);
    float2 dir = p / max(r, 0.001);
    float px = 1.5 / side;
    float a = 0.0;
    float outer = 0.385 + 0.075 * level + edge(dir, 9.0) * (0.03 + 0.16 * level);
    float mid = 0.37 + 0.04 * level + edge(dir, 4.0) * (0.03 + 0.11 * level);
    float core = 0.35 + 0.015 * level + edge(dir, 0.0) * (0.02 + 0.045 * level);
    a = max(a, 0.18 * smoothstep(outer + px, outer - px, r));
    a = max(a, 0.42 * smoothstep(mid + px, mid - px, r));
    a = max(a, smoothstep(core + px, core - px, r));
    return half4(tint.rgb * half(a), half(a));
}
"""
