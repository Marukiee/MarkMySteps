package nl.markmaaktmedia.markmysteps.next

import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.ime
import androidx.compose.foundation.layout.statusBars
import androidx.compose.foundation.relocation.BringIntoViewRequester
import androidx.compose.foundation.relocation.bringIntoViewRequester
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.ui.layout.boundsInWindow
import androidx.compose.ui.layout.onGloballyPositioned
import androidx.compose.runtime.withFrameNanos
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.ui.composed
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalWindowInfo
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.IntSize
import androidx.compose.ui.unit.dp

/**
 * Keeps a field well clear of the keyboard. On its own, a focused field only scrolls until its edge touches the keyboard (the
 * search in Mensen en delen sat half behind it). Once the keyboard has finished coming up, this scrolls the page or panel so the field
 * stands above it with [room] to spare under it: some air for a plain field, the first suggestions for a search.
 *
 * Put it on the field's box (the rounded row), so the whole box counts, not only the line of text in it.
 */
@OptIn(ExperimentalFoundationApi::class)
fun Modifier.clearOfKeyboard(room: Dp = 24.dp): Modifier = composed {
    val requester = remember { BringIntoViewRequester() }
    var focused by remember { mutableStateOf(false) }
    var size by remember { mutableStateOf(IntSize.Zero) }
    var bottom by remember { mutableFloatStateOf(0f) }
    val density = LocalDensity.current
    val keyboard = WindowInsets.ime.getBottom(density)
    val window = LocalWindowInfo.current.containerSize.height
    LaunchedEffect(focused, keyboard) {
        if (!focused || keyboard == 0) return@LaunchedEffect
        // Waits for the keyboard to stand still: every frame of its animation restarts this.
        kotlinx.coroutines.delay(90)
        val extra = with(density) { room.toPx() }
        requester.bringIntoView(Rect(0f, 0f, size.width.toFloat(), size.height + extra))
        // A page whose scroll runs on under the keyboard (the trip page, with room for the keyboard at its end) sees the
        // field as in view while the keyboard covers it. Then it asks once more, with the keyboard counted as room.
        withFrameNanos { }
        if (bottom + extra > window - keyboard + 1f) requester.bringIntoView(Rect(0f, 0f, size.width.toFloat(), size.height + extra + keyboard))
    }
    this.bringIntoViewRequester(requester)
        .onGloballyPositioned { size = it.size; bottom = it.boundsInWindow().bottom }
        .onFocusChanged { focused = it.hasFocus }
}

/**
 * A card of fields, such as signing in: while any field in it has focus, the whole card stands above the keyboard, so the
 * next field and the button are in sight too and not the focused field alone (Mark). It asks a moment after the field's own
 * [clearOfKeyboard], and the scroll then shows the largest of the two that fits. A card taller than the room above the
 * keyboard asks nothing, and the field decides. [room] is the air under the card; above it stays clear of the clock.
 */
@OptIn(ExperimentalFoundationApi::class)
fun Modifier.wholeClearOfKeyboard(room: Dp = 16.dp): Modifier = composed {
    val requester = remember { BringIntoViewRequester() }
    var focused by remember { mutableStateOf(false) }
    var size by remember { mutableStateOf(IntSize.Zero) }
    val density = LocalDensity.current
    val keyboard = WindowInsets.ime.getBottom(density)
    val clock = WindowInsets.statusBars.getTop(density)
    val window = LocalWindowInfo.current.containerSize.height
    LaunchedEffect(focused, keyboard) {
        if (!focused || keyboard == 0) return@LaunchedEffect
        kotlinx.coroutines.delay(140)
        val below = with(density) { room.toPx() }
        val above = clock + below
        if (above + size.height + below > window - keyboard) return@LaunchedEffect
        requester.bringIntoView(Rect(0f, -above, size.width.toFloat(), size.height + below))
    }
    this.bringIntoViewRequester(requester).onSizeChanged { size = it }.onFocusChanged { focused = it.hasFocus }
}

/**
 * Suggestions under a search field: once they are there, and each time the list gets longer, the page or panel scrolls just
 * enough to show them above the keyboard, with the field ([above] tall, over the list) still in sight. A list taller than the
 * room puts the field at the top and the rest under it. A shorter list moves nothing, so typing never makes the page bob.
 *
 * Put it on the list's own box (its AnimatedVisibility), after the field.
 */
@OptIn(ExperimentalFoundationApi::class)
fun Modifier.suggestionsInSight(count: Int, above: Dp): Modifier = composed {
    val requester = remember { BringIntoViewRequester() }
    var size by remember { mutableStateOf(IntSize.Zero) }
    var last by remember { mutableIntStateOf(0) }
    val density = LocalDensity.current
    val clock = WindowInsets.statusBars.getTop(density)
    LaunchedEffect(count) {
        val grew = count > last
        last = count
        if (!grew) return@LaunchedEffect
        // After the list has opened (260 ms) or grown (200 ms).
        kotlinx.coroutines.delay(300)
        val over = with(density) { above.toPx() + 16.dp.toPx() } + clock
        requester.bringIntoView(Rect(0f, -over, size.width.toFloat(), size.height.toFloat() + with(density) { 12.dp.toPx() }))
    }
    this.bringIntoViewRequester(requester).onSizeChanged { size = it }
}
