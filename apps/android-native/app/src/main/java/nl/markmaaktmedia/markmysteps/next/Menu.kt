package nl.markmaaktmedia.markmysteps.next

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.padding
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.graphics.drawscope.translate
import androidx.compose.ui.graphics.drawOutline
import androidx.compose.foundation.layout.offset
import androidx.compose.material3.DropdownMenuGroup
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.DropdownMenuPopup
import androidx.compose.material3.ExperimentalMaterial3ExpressiveApi
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.MenuDefaults
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import kotlinx.coroutines.launch
import androidx.compose.ui.draw.drawWithContent
import androidx.compose.runtime.getValue
import androidx.compose.runtime.setValue
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.luminance
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp

/** One line of a menu: its name and icon, a tick when [selected] is true, red when it removes something. */
class MenuEntry(
    val label: String,
    val icon: List<Shape24>,
    val danger: Boolean = false,
    val selected: Boolean? = null,
    /** Choices of one kind (a group of only inline entries) sit side by side as connected buttons. */
    val inline: Boolean = false,
    val onClick: () -> Unit,
)

/**
 * The one ⋯ menu of the whole app, Material 3 Expressive's segmented menu: each group a rounded block with a
 * small gap to the next, the corners between items tighter than the outer ones, a chosen option filled with
 * a tick. No shadow (the app has none apart from the bottom bar): the groups stand off what is under them by
 * their own tone and a fine edge. Every entry closes the menu before it acts.
 *
 * Felt: a light tick as it opens (so the button that opens it stays quiet), and a segment tick when a new
 * choice is picked. Plain actions leave the feel to what they do.
 */
@OptIn(ExperimentalMaterial3ExpressiveApi::class)
@Composable
fun AppMenu(expanded: Boolean, onDismiss: () -> Unit, groups: List<List<MenuEntry>>, anchorHeight: androidx.compose.ui.unit.Dp = 40.dp, buttonColor: Color? = null, onShowing: ((Float) -> Unit)? = null) {
    val cs = MaterialTheme.colorScheme
    val shown = groups.filter { it.isNotEmpty() }
    // Taken here, outside the popup: the popup's own view is gone by the time an entry acts.
    val haptics = rememberHaptics()
    androidx.compose.runtime.LaunchedEffect(expanded) { if (expanded) haptics(Haptic.Tap) }
    // It opens over the button it came from: its top on the button's top and its right edge on the button's
    // right edge, moved up only as far as needed to stay on screen. (The material popup shifted itself by the
    // room below, so a fixed offset landed differently on every card.)
    // It grows out of the ⋯ button itself: at the start the shape is exactly that round button, then it opens
    // from the button's corner into the menu; closing (a choice, or a tap beside it) folds it back into the
    // button. So button and menu are one movement, not a block that appears next to a circle.
    val open = androidx.compose.runtime.remember { androidx.compose.animation.core.Animatable(0f) }
    androidx.compose.runtime.LaunchedEffect(expanded) {
        if (expanded) open.animateTo(1f, androidx.compose.animation.core.tween(240, easing = androidx.compose.animation.core.CubicBezierEasing(0.2f, 0f, 0f, 1f)))
        else open.animateTo(0f, androidx.compose.animation.core.tween(220, easing = androidx.compose.animation.core.FastOutSlowInEasing))
    }
    // While it is out, the button it grows from is hidden (the menu is that button now), so the round button
    // never peeks out past the menu's corner; it is back the moment the menu has folded into it.
    val showing = expanded || open.value > 0f
    // How far the button is gone: it hands over to the menu in the first part of opening and comes back in the
    // last part of closing, a crossfade, so its own glass never jumps back in one frame.
    val handover = if (showing) (open.value / 0.3f).coerceIn(0f, 1f) else 0f
    androidx.compose.runtime.SideEffect { onShowing?.invoke(handover) }
    // The popup below takes no keys (see there), so Back is caught here: it closes the menu first. Composed only
    // while open, so it is the newest handler and wins over the page's own. Predictive: the menu folds back toward
    // its button with the thumb, letting go folds it the rest of the way, pulling back opens it again.
    val stillOpen by androidx.compose.runtime.rememberUpdatedState(expanded)
    if (expanded) androidx.activity.compose.PredictiveBackHandler { events ->
        try {
            events.collect { e -> open.snapTo(1f - 0.35f * e.progress) }
            onDismiss()
        } catch (e: kotlin.coroutines.cancellation.CancellationException) {
            if (stillOpen) kotlinx.coroutines.withContext(kotlinx.coroutines.NonCancellable) { open.animateTo(1f, androidx.compose.animation.core.tween(200, easing = androidx.compose.animation.core.CubicBezierEasing(0.2f, 0f, 0f, 1f))) }
            throw e
        }
    }
    // The popup lets touches through so one swipe beside it closes it and scrolls the page at once. A plain tap
    // beside it should only close it, not also open the trip underneath (Mark: back closes the top layer):
    // MainActivity turns such a tap into a cancel while this says a menu is out (see MenuGate).
    if (expanded) androidx.compose.runtime.DisposableEffect(Unit) {
        MenuGate.open++
        onDispose { MenuGate.open--; MenuGate.closedAt = android.os.SystemClock.uptimeMillis() }
    }
    if (!showing) return
    // The button it came from, as the popup is placed on it.
    var anchor by androidx.compose.runtime.remember { androidx.compose.runtime.mutableStateOf(androidx.compose.ui.unit.IntSize.Zero) }
    // The button's place in the menu: x from the menu's right edge, y from its top (0, 0 when it opens downwards).
    var anchorAt by androidx.compose.runtime.remember { androidx.compose.runtime.mutableStateOf(androidx.compose.ui.unit.IntOffset.Zero) }
    val margin = with(androidx.compose.ui.platform.LocalDensity.current) { 12.dp.roundToPx() }
    val position = androidx.compose.runtime.remember(margin) {
        object : androidx.compose.ui.window.PopupPositionProvider {
            override fun calculatePosition(anchorBounds: androidx.compose.ui.unit.IntRect, windowSize: androidx.compose.ui.unit.IntSize, layoutDirection: androidx.compose.ui.unit.LayoutDirection, popupContentSize: androidx.compose.ui.unit.IntSize): androidx.compose.ui.unit.IntOffset {
                if (anchor != anchorBounds.size) anchor = anchorBounds.size
                val x = (anchorBounds.right - popupContentSize.width).coerceIn(margin, maxOf(margin, windowSize.width - popupContentSize.width - margin))
                // Room below: its top on the button's top. No room (a trip low on the screen): it opens upwards, its
                // bottom on the button's bottom, so it still grows out of the button instead of from above it.
                val fits = anchorBounds.top + popupContentSize.height <= windowSize.height - margin
                val y = (if (fits) anchorBounds.top else anchorBounds.bottom - popupContentSize.height)
                    .coerceIn(margin, maxOf(margin, windowSize.height - popupContentSize.height - margin))
                // Where the button sits inside the menu, for the shape to start from.
                val at = androidx.compose.ui.unit.IntOffset((x + popupContentSize.width) - anchorBounds.right, anchorBounds.top - y)
                if (anchorAt != at) anchorAt = at
                return androidx.compose.ui.unit.IntOffset(x, y)
            }
        }
    }
    val motion = MaterialTheme.motionScheme
    // Not focusable (Mark): a touch beside it reaches the page as well, so a swipe that closes the menu scrolls
    // at once instead of only closing it, as the planner's menu does.
    androidx.compose.ui.window.Popup(popupPositionProvider = position, onDismissRequest = { MenuGate.closedBeside(); onDismiss() }, properties = androidx.compose.ui.window.PopupProperties(focusable = false, dismissOnClickOutside = true)) {
      val density = androidx.compose.ui.platform.LocalDensity.current
      // The menu's outer corners: the inner ones (24 dp) plus the 4 dp they sit inside it, so they run alike.
      val cornerFull = with(density) { 28.dp.toPx() }
      val menuScope = androidx.compose.runtime.rememberCoroutineScope()
      androidx.compose.foundation.layout.Box(
        Modifier.graphicsLayer {
            val k = open.value
            val aw = anchor.width.toFloat().coerceAtLeast(1f); val ah = anchor.height.toFloat().coerceAtLeast(1f)
            val full = this.size
            val r = ah / 2f + (cornerFull - ah / 2f) * k
            // A rounded box that starts as the button, wherever it sits in the menu (top right when it opens
            // downwards, bottom right when it opens upwards), and grows from there to the whole menu.
            val bRight = full.width - anchorAt.x; val bTop = anchorAt.y.toFloat()
            val left = (bRight - aw) * (1f - k)
            val top = bTop * (1f - k)
            val right = bRight + (full.width - bRight) * k
            val bottom = (bTop + ah) + (full.height - bTop - ah) * k
            shape = object : androidx.compose.ui.graphics.Shape {
                override fun createOutline(size: androidx.compose.ui.geometry.Size, layoutDirection: androidx.compose.ui.unit.LayoutDirection, density: androidx.compose.ui.unit.Density) =
                    androidx.compose.ui.graphics.Outline.Rounded(androidx.compose.ui.geometry.RoundRect(left, top, right, bottom, androidx.compose.ui.geometry.CornerRadius(r)))
            }
            clip = true
            alpha = handover
        },
      ) {
      androidx.compose.foundation.layout.Box(Modifier.drawWithContent {
          drawContent()
          // It starts in the button's own colour and passes into the menu's, so it plainly comes out of it.
          val tint = (1f - open.value / 0.55f).coerceIn(0f, 1f)
          if (tint > 0f) drawRect(buttonColor ?: cs.surfaceContainerHigh, alpha = tint)
      }) {
      androidx.compose.foundation.layout.Box(Modifier.graphicsLayer { alpha = ((open.value - 0.1f) / 0.6f).coerceIn(0f, 1f) }) {
      // As wide as its widest line needs, within a calm range; never the width of the screen.
      androidx.compose.foundation.layout.Column(Modifier.width(androidx.compose.foundation.layout.IntrinsicSize.Max).widthIn(min = 200.dp, max = 300.dp)) {
        val text = TextStyle(fontFamily = Inter, fontWeight = FontWeight(500), fontSize = 15.sp)
        val edge = BorderStroke(1.dp, cs.outlineVariant.copy(alpha = 0.55f))
        // White in light mode, the highest tone in dark: the menu stands off the beige rows and cards it opens over
        // (Mark, choice A in the UI hunt). In the same tone as the menu the first group blended into the card under it.
        val menuTone = if (cs.background.luminance() > 0.5f) cs.surfaceContainerLowest else cs.surfaceContainerHighest
        shown.forEachIndexed { g, entries ->
            if (g > 0) Spacer(Modifier.height(MenuDefaults.GroupSpacing))
            val outer = 28.dp; val tight = 10.dp
            val groupShape = androidx.compose.foundation.shape.RoundedCornerShape(
                topStart = if (g == 0) outer else tight, topEnd = if (g == 0) outer else tight,
                bottomStart = if (g == shown.lastIndex) outer else tight, bottomEnd = if (g == shown.lastIndex) outer else tight,
            )
            DropdownMenuGroup(
                shapes = androidx.compose.material3.MenuGroupShapes(groupShape, groupShape),
                // Room to breathe: the choices side by side never squeeze.
                modifier = Modifier.fillMaxWidth().widthIn(min = 248.dp),
                containerColor = menuTone,
                tonalElevation = 0.dp,
                shadowElevation = 0.dp,
                border = edge,
            ) {
                // Choices of one kind side by side, then the plain lines, all in the same group.
                val inlines = entries.filter { it.inline }
                val lines = entries.filterNot { it.inline }
                // The choice tapped, shown at once while the real change waits until the menu has folded away.
                var picked by androidx.compose.runtime.remember { androidx.compose.runtime.mutableStateOf<Int?>(null) }
                // Measured on screen: the group's own edge above and below its items was 9 px against 11 px at the
                // sides. A little more top and bottom makes all four the same.
                if (inlines.isEmpty()) Spacer(Modifier.height(0.25.dp))
                if (inlines.isNotEmpty()) {
                    // One choice out of a few: connected buttons side by side, the chosen one filled.
                    androidx.compose.foundation.layout.Row(
                        // On the same edges as the lines under it, and the same gap above and below it as beside it
                        // and between the lines (measured on the phone: 10 px all round). The group already adds a
                        // little at its top and between items, hence the uneven numbers.
                        Modifier.fillMaxWidth().padding(start = 4.dp, end = 4.dp, top = 2.1.dp, bottom = 1.5.dp),
                        horizontalArrangement = androidx.compose.foundation.layout.Arrangement.spacedBy(androidx.compose.material3.ButtonGroupDefaults.ConnectedSpaceBetween),
                    ) {
                        inlines.forEachIndexed { i, e ->
                            val on = if (picked != null) picked == i else e.selected == true
                            androidx.compose.material3.ToggleButton(
                                checked = on,
                                // The choice shows first (the pill moves over), the menu folds away, and only then does
                                // the choice happen. Done the other way round, a card that changed size took its own ⋯
                                // with it, and the menu vanished at once instead of folding away (Mark).
                                onCheckedChange = {
                                    if (picked == null) {
                                        if (!on) haptics(Haptic.Tick)
                                        picked = i
                                        menuScope.launch {
                                            if (!on) kotlinx.coroutines.delay(260)
                                            onDismiss()
                                            kotlinx.coroutines.delay(240)
                                            if (!on) e.onClick()
                                        }
                                    }
                                },
                                modifier = Modifier.weight(1f).height(52.dp),
                                // Squarer where they meet, and the chosen one morphs into a full pill.
                                shapes = run {
                                    val outer = 24.dp; val inner = 8.dp
                                    val base = androidx.compose.foundation.shape.RoundedCornerShape(
                                        topStart = if (i == 0) outer else inner, bottomStart = if (i == 0) outer else inner,
                                        topEnd = if (i == inlines.lastIndex) outer else inner, bottomEnd = if (i == inlines.lastIndex) outer else inner,
                                    )
                                    androidx.compose.material3.ToggleButtonShapes(base, base, androidx.compose.foundation.shape.CircleShape)
                                },
                                colors = androidx.compose.material3.ToggleButtonDefaults.toggleButtonColors(
                                    containerColor = cs.surfaceContainerLow, contentColor = cs.onSurface,
                                    checkedContainerColor = cs.primary, checkedContentColor = cs.onPrimary,
                                ),
                                contentPadding = androidx.compose.foundation.layout.PaddingValues(horizontal = 4.dp),
                            ) {
                                Text(e.label, maxLines = 1, style = text)
                            }
                        }
                    }
                }
                lines.forEachIndexed { i, e ->
                    val on = e.selected == true
                    val tint = when { e.danger -> cs.error; on -> cs.onPrimaryContainer; else -> cs.onSurface }
                    // Concentric with the menu: 24 dp where an item meets the menu's 28 dp corner, tight elsewhere.
                    val itemShape = run {
                        val edge = 24.dp; val tight = 6.dp
                        val top = if (g == 0 && inlines.isEmpty() && i == 0) edge else tight
                        val bottom = if (g == shown.lastIndex && i == lines.lastIndex) edge else tight
                        androidx.compose.foundation.shape.RoundedCornerShape(topStart = top, topEnd = top, bottomStart = bottom, bottomEnd = bottom)
                    }
                    DropdownMenuItem(
                        selected = on,
                        onClick = { if (e.selected == false) haptics(Haptic.Tick); onDismiss(); e.onClick() },
                        text = { Text(e.label, maxLines = 2, overflow = TextOverflow.Ellipsis, style = text, color = tint) },
                        // Its own fill in a true rounded rectangle: the item's built in shape is drawn as a morphable
                        // polygon whose corners measured flatter (about 21 dp) than asked, so they did not run
                        // alongside the menu's corner.
                        modifier = run {
                            val fill = if (on) cs.primaryContainer else menuTone
                            Modifier.drawBehind {
                                // The item's own margin inside the group, as Material leaves it (measured on screen).
                                val ix = 4.dp.toPx(); val iy = 2.dp.toPx()
                                val o = itemShape.createOutline(androidx.compose.ui.geometry.Size(size.width - 2 * ix, size.height - 2 * iy), layoutDirection, this)
                                translate(ix, iy) { drawOutline(o, fill) }
                            }
                        },
                        shapes = androidx.compose.material3.MenuItemShapes(itemShape, itemShape),
                        leadingIcon = { LineIcon(e.icon, tint, size = 20.dp) },
                        trailingIcon = if (on) ({ LineIcon(Glyphs.check, tint, size = 18.dp, stroke = 2.4f) }) else null,
                        // The chosen one in the app's own warm accent, not the scheme's teal.
                        colors = MenuDefaults.selectableItemColors(containerColor = Color.Transparent, selectedContainerColor = Color.Transparent),
                    )
                }
                Spacer(Modifier.height(0.25.dp))
            }
        }
    }
      }
      }
      }
    }
}

/**
 * Whether an [AppMenu] is out, for MainActivity: a tap that starts while one is out (or the moment it closes)
 * only closes it. A touch that moves past the touch slop is a swipe and goes through as before.
 */
object MenuGate {
    var open = 0
    var closedAt = 0L

    /**
     * A menu was just closed by a touch beside it. The back swipe from the screen's edge starts with such a touch,
     * so the menu is already folding shut when that swipe reaches the app; for a moment the swipe ends at the menu
     * ([MenuBackGrace]) instead of also closing the page under it (Mark: back closes the top layer, only that one).
     */
    var lately by androidx.compose.runtime.mutableStateOf(false)
        private set
    private var grace: kotlinx.coroutines.Job? = null
    private val scope = kotlinx.coroutines.MainScope()

    fun closedBeside() {
        lately = true
        grace?.cancel()
        grace = scope.launch { kotlinx.coroutines.delay(BackGraceMs); lately = false }
    }
}

/** How long after a menu closed by a touch beside it a back swipe still belongs to that menu. */
private const val BackGraceMs = 500L

/**
 * Catches the back swipe whose first touch closed a menu (see [MenuGate.closedBeside]): it ends here, with the menu
 * folding shut, and the page stays. Composed only in that moment, so it is the newest handler and comes first.
 */
@androidx.compose.runtime.Composable
fun MenuBackGrace() {
    var inGesture by androidx.compose.runtime.remember { androidx.compose.runtime.mutableStateOf(false) }
    if (MenuGate.lately || inGesture) androidx.activity.compose.PredictiveBackHandler { events ->
        inGesture = true
        try { events.collect { } } finally { inGesture = false }
    }
}
