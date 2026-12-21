package nl.markmaaktmedia.markmysteps.next

import androidx.compose.ui.unit.Dp
import androidx.compose.foundation.layout.asPaddingValues
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.background
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.WindowInsetsSides
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.ime
import androidx.compose.foundation.layout.navigationBars
import androidx.compose.foundation.layout.only
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.union
import androidx.compose.foundation.layout.windowInsetsPadding
import androidx.compose.material3.BottomSheetDefaults
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.RectangleShape
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.ExperimentalMaterial3ExpressiveApi
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.MotionScheme
import androidx.compose.material3.rememberModalBottomSheetState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import kotlinx.coroutines.launch
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material3.Text
import androidx.compose.ui.Alignment
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.LineBreak
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.sp

/** What a sheet's content can do: close the sheet the same way a swipe or back does. */
interface AppSheetScope : ColumnScope {
    fun close()
}

/**
 * The motion of PixelPlayer's Connect device panel, exactly: the expressive scheme, but closing with a calm
 * 380 ms slide instead of the quick effects motion (made for small fades, it made the whole sheet jump away).
 */
@OptIn(ExperimentalMaterial3ExpressiveApi::class)
private object PanelMotion : MotionScheme by MotionScheme.expressive() {
    override fun <T> fastEffectsSpec(): androidx.compose.animation.core.FiniteAnimationSpec<T> =
        androidx.compose.animation.core.tween(380, easing = androidx.compose.animation.core.FastOutSlowInEasing)
}

/**
 * The one bottom sheet of the whole app: Material's own sheet with the motion of PixelPlayer's Connect device
 * panel, so it goes up and down exactly as that one does. Dragging, throwing it down, a tap beside it and the
 * back gesture are Material's own. It opens fully at once, so one back closes it.
 *
 * [floating] is for a small panel of a field or two (Reis volgen, a password, Hernoemen): a card with round corners
 * and room on both sides that floats just above the keyboard and rides up with it, instead of a sheet that runs on
 * down under the keyboard (Mark). Panels with a lot in them stay full sheets.
 *
 * [runsOn] is for a sheet that ends in something that scrolls: it runs on under the navigation bar, as the pages do,
 * instead of stopping at a bare strip above it (Mark). Its content keeps the bar's room itself, at the end of what
 * scrolls: navigationBarsPadding after verticalScroll, or [barRoom] in a list.
 */
@OptIn(ExperimentalMaterial3Api::class, ExperimentalMaterial3ExpressiveApi::class)
@Composable
fun AppSheet(onDismiss: () -> Unit, floating: Boolean = false, runsOn: Boolean = false, content: @Composable AppSheetScope.() -> Unit) {
    val cs = MaterialTheme.colorScheme
    MaterialTheme(colorScheme = cs, typography = MaterialTheme.typography, shapes = MaterialTheme.shapes, motionScheme = PanelMotion) {
        val state = rememberModalBottomSheetState(skipPartiallyExpanded = true)
        val scope = rememberCoroutineScope()
        var closing by remember { mutableStateOf(false) }
        // Closing from inside (a choice made) slides it away the same way a swipe does, then it is gone.
        val close: () -> Unit = {
            if (!closing) {
                closing = true
                scope.launch { state.hide() }.invokeOnCompletion { onDismiss() }
            }
        }
        ModalBottomSheet(
            onDismissRequest = onDismiss,
            sheetState = state,
            shape = if (floating) RectangleShape else RoundedCornerShape(topStart = 28.dp, topEnd = 28.dp),
            containerColor = if (floating) Color.Transparent else cs.surfaceContainerLow,
            tonalElevation = 0.dp,
            dragHandle = if (floating) null else { { BottomSheetDefaults.DragHandle() } },
            contentWindowInsets = when {
                floating -> { { WindowInsets(0) } }
                runsOn -> { { BottomSheetDefaults.windowInsets.only(WindowInsetsSides.Top + WindowInsetsSides.Horizontal) } }
                else -> { { BottomSheetDefaults.windowInsets } }
            },
        ) {
            val body = if (floating) {
                // The room around the card is the scrim's: a tap there closes the panel, as a tap above it does.
                Modifier.pointerInput(Unit) { detectTapGestures { close() } }
                    .windowInsetsPadding(WindowInsets.ime.union(WindowInsets.navigationBars).only(WindowInsetsSides.Bottom))
                    .padding(start = FloatingMargin, end = FloatingMargin, bottom = FloatingMargin)
                    .fillMaxWidth()
                    .clip(RoundedCornerShape(28.dp))
                    .background(cs.surfaceContainerLow)
                    .pointerInput(Unit) { detectTapGestures { } }
                    .padding(top = 22.dp, bottom = 20.dp)
            } else Modifier.imePadding()
            Column(body) {
                val inner = this
                val sheetScope = remember(inner) {
                    object : AppSheetScope, ColumnScope by inner {
                        override fun close() = close()
                    }
                }
                sheetScope.content()
            }
        }
    }
}

/** The room under the last row of a list in a sheet that runs on under the navigation bar: [extra] above the bar. */
@Composable
fun barRoom(extra: Dp): PaddingValues = PaddingValues(bottom = extra + WindowInsets.navigationBars.asPaddingValues().calculateBottomPadding())

/** The room on both sides of a floating panel and between it and the keyboard. */
private val FloatingMargin = 12.dp

/** The room around the cross, at the sides and under the button of a small panel: the same everywhere. */
val PanelEdge = 22.dp

/**
 * The head of a small panel (an invitation, a copied link): what it is about and one line more on the left, a round
 * cross at the right in place of a Later or Not now under the button (Mark). [closeLabel] is what the cross says aloud.
 */
@Composable
fun PanelHead(title: String, line: AnnotatedString?, closeLabel: String, onClose: () -> Unit, modifier: Modifier = Modifier) {
    val cs = MaterialTheme.colorScheme
    // With only a title it stands beside the middle of the cross; with a line under it both start at the top.
    Row(modifier, verticalAlignment = if (line == null) Alignment.CenterVertically else Alignment.Top) {
        Column(Modifier.weight(1f).padding(start = 4.dp, end = 12.dp)) {
            Text(title, style = TextStyle(fontFamily = Outfit, fontWeight = FontWeight(650), fontSize = 24.sp, lineHeight = 28.sp, color = cs.onSurface, lineBreak = LineBreak.Heading))
            if (line != null) Text(
                line, maxLines = 2, overflow = TextOverflow.Ellipsis,
                style = TextStyle(fontFamily = Inter, fontWeight = FontWeight(500), fontSize = 14.sp, lineHeight = 19.sp, color = cs.onSurfaceVariant), modifier = Modifier.padding(top = 4.dp),
            )
        }
        Box(
            Modifier.size(44.dp).clip(CircleShape).background(cs.surfaceContainerHighest).clickable(role = Role.Button) { onClose() }.semantics { contentDescription = closeLabel },
            contentAlignment = Alignment.Center,
        ) { LineIcon(listOf(P("M18 6 6 18"), P("m6 6 12 12")), cs.onSurface, size = 20.dp, stroke = 2.2f) }
    }
}
