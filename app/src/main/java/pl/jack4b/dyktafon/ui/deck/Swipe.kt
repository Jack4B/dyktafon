package pl.jack4b.dyktafon.ui.deck

import androidx.compose.animation.core.Spring
import androidx.compose.animation.core.animate
import androidx.compose.animation.core.spring
import androidx.compose.animation.core.tween
import androidx.compose.foundation.background
import androidx.compose.foundation.gestures.Orientation
import androidx.compose.foundation.gestures.detectHorizontalDragGestures
import androidx.compose.foundation.gestures.draggable
import androidx.compose.foundation.gestures.rememberDraggableState
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Icon
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.derivedStateOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.composed
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.semantics.CustomAccessibilityAction
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.semantics.customActions
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.dp
import kotlin.math.abs
import kotlin.math.roundToInt
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import pl.jack4b.dyktafon.ui.theme.Deck
import pl.jack4b.dyktafon.ui.theme.Type

/** @param removes element po tej akcji znika, więc wiersz odjeżdża poza ekran zamiast wracać */
data class SwipeAction(val label: String, val icon: ImageVector, val danger: Boolean = false, val removes: Boolean = false, val run: () -> Unit)

/** Po ilu procentach szerokości puszczenie palca wykonuje akcję. Szybkie machnięcie nie wystarczy, żeby nie usuwać przypadkiem. */
const val SWIPE_TRIGGER = 0.3f

fun swipeTriggered(offset: Float, width: Int) = width > 0 && abs(offset) >= width * SWIPE_TRIGGER

/** Wiersz przesuwany w bok. Te same akcje są dostępne dla czytnika ekranu bez gestu. */
@Composable
fun SwipeRow(toLeft: SwipeAction?, toRight: SwipeAction?, modifier: Modifier = Modifier, content: @Composable () -> Unit) {
    // Zwykły stan, zapisywany od razu: przesunięcie w korutynie mogłoby dotrzeć po puszczeniu i przerwać animację z akcją.
    var offset by remember { mutableFloatStateOf(0f) }
    var settling by remember { mutableStateOf<Job?>(null) }
    var width by remember { mutableIntStateOf(0) }
    val scope = rememberCoroutineScope()
    val haptic = LocalHapticFeedback.current
    val left by rememberUpdatedState(toLeft)
    val right by rememberUpdatedState(toRight)
    val armed by remember { derivedStateOf { swipeTriggered(offset, width) } }
    val side by remember { derivedStateOf { if (offset < 0) -1 else if (offset > 0) 1 else 0 } }
    val shape = RoundedCornerShape(if (Deck.modern) 24.dp else 4.dp)

    Box(
        modifier.fillMaxWidth().onSizeChanged { width = it.width }
            .semantics {
                customActions = listOfNotNull(toLeft, toRight).map { a -> CustomAccessibilityAction(a.label) { a.run(); true } }
            }
            .draggable(
                rememberDraggableState { delta ->
                    val next = (offset + delta).coerceIn(if (left == null) 0f else -width.toFloat(), if (right == null) 0f else width.toFloat())
                    val was = swipeTriggered(offset, width)
                    if (was != swipeTriggered(next, width)) haptic.performHapticFeedback(if (was) HapticFeedbackType.SegmentTick else HapticFeedbackType.GestureThresholdActivate)
                    offset = next
                },
                Orientation.Horizontal,
                enabled = toLeft != null || toRight != null,
                onDragStarted = { settling?.cancel() },
                onDragStopped = {
                    val action = if (offset < 0) left else right
                    val run = action != null && swipeTriggered(offset, width)
                    settling = scope.launch {
                        if (run && action.removes) {
                            animate(offset, if (offset < 0) -width.toFloat() else width.toFloat(), animationSpec = tween(160)) { v, _ -> offset = v }
                            action.run()
                            delay(500) // gdyby element jednak został, wiersz wraca na miejsce
                            offset = 0f
                        } else {
                            if (run) action.run()
                            animate(offset, 0f, animationSpec = spring(stiffness = Spring.StiffnessMediumLow)) { v, _ -> offset = v }
                        }
                    }
                },
            ),
    ) {
        val action = if (side < 0) toLeft else if (side > 0) toRight else null
        if (action != null) {
            val color = if (action.danger) Deck.Rec else Deck.Vfd
            val ink = if (action.danger) Deck.OnRec else Deck.OnVfd
            Row(
                Modifier.matchParentSize().clip(shape).background(if (armed) color else Deck.Raised).padding(horizontal = 22.dp).clearAndSetSemantics {},
                if (side < 0) Arrangement.End else Arrangement.Start, Alignment.CenterVertically,
            ) {
                val tint = if (armed) ink else Deck.Ink
                Icon(action.icon, null, Modifier.size(24.dp).graphicsLayer { val k = if (armed) 1.15f else 0.95f; scaleX = k; scaleY = k }, tint)
                Spacer(Modifier.width(10.dp))
                Text(action.label, color = tint, style = Type.Strong)
            }
        }
        Box(Modifier.offset { IntOffset(offset.roundToInt(), 0) }.background(if (side == 0) Color.Transparent else Deck.Ground)) { content() }
    }
}

/** Przeciągnięcie w bok jako przeskok: w lewo następne, w prawo poprzednie. */
fun Modifier.swipeToSkip(onPrevious: () -> Unit, onNext: () -> Unit): Modifier = composed {
    val previous by rememberUpdatedState(onPrevious)
    val next by rememberUpdatedState(onNext)
    val haptic = LocalHapticFeedback.current
    pointerInput(Unit) {
        var sum = 0f
        detectHorizontalDragGestures(
            onDragStart = { sum = 0f },
            onDragEnd = {
                if (abs(sum) > 56.dp.toPx()) {
                    haptic.performHapticFeedback(HapticFeedbackType.SegmentTick)
                    if (sum < 0) next() else previous()
                }
            },
        ) { change, dx ->
            change.consume()
            sum += dx
        }
    }
}
