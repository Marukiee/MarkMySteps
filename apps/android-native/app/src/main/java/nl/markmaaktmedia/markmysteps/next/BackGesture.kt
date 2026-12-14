package nl.markmaaktmedia.markmysteps.next

import androidx.activity.BackEventCompat
import androidx.activity.compose.PredictiveBackHandler
import androidx.compose.animation.core.CubicBezierEasing
import androidx.compose.animation.core.animate
import androidx.compose.animation.core.tween
import androidx.compose.runtime.Composable
import androidx.compose.runtime.Stable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import kotlinx.coroutines.NonCancellable
import kotlinx.coroutines.withContext

/**
 * How far a predictive back gesture has come (0 at rest, 1 at the end) and from which edge. A page or a step that has
 * nothing composed under it (a step of signing in, a screen of its own) follows the thumb with [followsBack]: it moves
 * toward the side the gesture goes and shrinks a little, letting go goes back, pulling back puts it in place again.
 */
@Stable
class BackProgress {
    var value by mutableFloatStateOf(0f)
        internal set
    var fromLeft by mutableStateOf(true)
        internal set
}

private val Emphasized = CubicBezierEasing(0.2f, 0f, 0f, 1f)

/**
 * The predictive back gesture of a page or step: [onBack] once the thumb lets go. After that the page eases back to rest
 * while what [onBack] changed animates in its own way (the step slides, the page fades), so nothing jumps.
 */
@Composable
fun rememberPredictiveBack(enabled: Boolean, onBack: () -> Unit): BackProgress {
    val state = remember { BackProgress() }
    val current by rememberUpdatedState(onBack)
    PredictiveBackHandler(enabled) { events ->
        try {
            events.collect { e ->
                state.fromLeft = e.swipeEdge != BackEventCompat.EDGE_RIGHT
                state.value = e.progress
            }
            current()
            withContext(NonCancellable) { animate(state.value, 0f, animationSpec = tween(300, easing = Emphasized)) { v, _ -> state.value = v } }
        } catch (e: kotlin.coroutines.cancellation.CancellationException) {
            withContext(NonCancellable) { animate(state.value, 0f, animationSpec = tween(200, easing = Emphasized)) { v, _ -> state.value = v } }
            throw e
        }
    }
    return state
}

/** Moves with [back]: up to [shift] toward the side the gesture goes, and [shrink] smaller (0.06 is 94 percent). */
fun Modifier.followsBack(back: BackProgress, shift: Dp = 28.dp, shrink: Float = 0.06f): Modifier = graphicsLayer {
    val p = Emphasized.transform(back.value.coerceIn(0f, 1f))
    translationX = (if (back.fromLeft) 1f else -1f) * shift.toPx() * p
    val k = 1f - shrink * p
    scaleX = k; scaleY = k
}
