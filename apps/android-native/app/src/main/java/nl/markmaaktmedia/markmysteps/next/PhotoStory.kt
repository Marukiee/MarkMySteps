package nl.markmaaktmedia.markmysteps.next

import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.SizeTransform
import androidx.compose.animation.core.FastOutSlowInEasing
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.tween
import androidx.compose.animation.expandVertically
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.shrinkVertically
import androidx.compose.animation.togetherWith
import androidx.compose.foundation.background
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateMapOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.onClick
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.KeyboardCapitalization
import androidx.compose.ui.text.rememberTextMeasurer
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Constraints
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import kotlinx.coroutines.launch

/*
 * The story with one photo, as Google Photos has it (Mark): a short text the travellers write together, read by
 * everybody who may see the trip. It stands at the bottom of the viewer; on the timeline a small flag says it is there.
 */

/**
 * What you wrote just now, shown at once. A photo list read before that still carries the old words, and the viewer keeps
 * the list it was opened with; a list with anything else in it is newer, so that one counts.
 */
object PhotoStories {
    private class Written(val before: String?, val now: String?)

    private val written = mutableStateMapOf<String, Written>()

    fun of(m: Media): String? = written[m.id].let { w -> if (w != null && m.caption == w.before) w.now else m.caption }

    fun keep(m: Media, now: String?) { written[m.id] = Written(m.caption, now) }
}

private val StoryStyle = TextStyle(fontFamily = Outfit, fontWeight = FontWeight(450), fontSize = 16.5.sp, lineHeight = 23.sp, color = Color.White)

/** As many lines as a story shows before it is tapped. */
private const val StoryLines = 3

/**
 * The story in the viewer: three lines, and a tap opens the rest up to [most] high, after which the words scroll. Another
 * photo starts closed again; its words come up once the last ones are gone, never through each other.
 */
@Composable
fun StoryInViewer(photo: String, story: String?, most: Dp, modifier: Modifier = Modifier) {
    AnimatedContent(
        photo to story, modifier,
        transitionSpec = {
            fadeIn(tween(200, delayMillis = 90)) togetherWith fadeOut(tween(90)) using
                SizeTransform(clip = false) { _, _ -> tween(260, easing = FastOutSlowInEasing) }
        },
        label = "story",
    ) { (_, text) ->
        if (text == null) Box(Modifier.fillMaxWidth()) else StoryWords(text, most, Modifier.padding(bottom = 14.dp))
    }
}

@Composable
private fun StoryWords(text: String, most: Dp, modifier: Modifier) = BoxWithConstraints(modifier.fillMaxWidth()) {
    val density = LocalDensity.current
    val haptics = rememberHaptics()
    val measurer = rememberTextMeasurer()
    val words = remember(text, constraints.maxWidth, density) { measurer.measure(text, StoryStyle, constraints = Constraints(maxWidth = constraints.maxWidth)) }
    val more = words.lineCount > StoryLines
    // An empty line between two paragraphs is no line to stop on: the dots would stand there all alone.
    val shown = (minOf(words.lineCount, StoryLines) downTo 1).first { n -> n == 1 || text.substring(words.getLineStart(n - 1), words.getLineEnd(n - 1)).isNotBlank() }
    val closed = words.getLineBottom(shown - 1)
    val opened = with(density) {
        // Cut halfway a line when there is still more: that shows it scrolls.
        val line = StoryStyle.lineHeight.toPx()
        val room = most.toPx()
        if (words.size.height <= room) words.size.height.toFloat() else ((room / line).toInt() - 0.5f) * line
    }
    var open by remember { mutableStateOf(false) }
    val high by animateFloatAsState(if (open) opened else closed, tween(280, easing = FastOutSlowInEasing), label = "open")
    val scroll = rememberScrollState()
    LaunchedEffect(open) { if (!open) scroll.animateScrollTo(0, tween(280, easing = FastOutSlowInEasing)) }
    // The whole text stays there until it is closed again, so nothing is cut off while it still shows.
    val whole = open || high > closed + 1f
    // Cut off at the end of a paragraph, the full stop makes way for the dots ("... ook zo…", not "ook zo.…").
    val short = remember(text, shown, words) {
        val end = words.getLineEnd(shown - 1)
        if (more && text.getOrNull(end) == '\n' || more && text.getOrNull(end - 1) == '\n') text.take(end).trimEnd().trimEnd('.', ',', ';', ':') + "\u2026" else text
    }
    Text(
        if (whole) text else short, style = StoryStyle, maxLines = if (whole) Int.MAX_VALUE else shown, overflow = TextOverflow.Ellipsis,
        modifier = Modifier.fillMaxWidth().height(with(density) { high.toDp() })
            // Only a story that is longer takes the finger; a short one leaves the swipe to the photo under it.
            .then(if (!more) Modifier else Modifier
                .pointerInput(Unit) { detectTapGestures { haptics(Haptic.Tap); open = !open } }
                .semantics { onClick { open = !open; true } })
            .verticalScroll(scroll, enabled = open),
    )
}

/** The small panel above the keyboard where the story is written, changed, or (emptied) taken away. */
@Composable
fun StorySheet(trip: Trip, photo: Media, onDismiss: () -> Unit) {
    val cs = MaterialTheme.colorScheme
    val haptics = rememberHaptics()
    val scope = rememberCoroutineScope()
    val before = remember { PhotoStories.of(photo).orEmpty() }
    // Kept when the phone is turned: half a story is not lost.
    var draft by androidx.compose.runtime.saveable.rememberSaveable { mutableStateOf(before) }
    var busy by remember { mutableStateOf(false) }
    var error by remember { mutableStateOf<String?>(null) }
    HapticOn(error, Haptic.Reject)
    AppSheet(onDismiss = onDismiss, floating = true) {
        val sheet = this
        // The floating panel keeps 20 under its content; two more and it is as far from the edge as at the sides.
        // With the phone on its side there is hardly any room above the keyboard: then it scrolls, and the button stays in reach.
        Column(Modifier.padding(start = PanelEdge, end = PanelEdge, bottom = 2.dp).verticalScroll(rememberScrollState())) {
            PanelHead(
                stringResource(if (photo.video) R.string.photostory_title_video else R.string.photostory_title), null,
                stringResource(R.string.common_close), { sheet.close() },
            )
            val room = rememberNameRoom()
            val focus = remember { FocusRequester() }
            LaunchedEffect(Unit) { runCatching { focus.requestFocus() } }
            val style = TextStyle(fontFamily = Outfit, fontWeight = FontWeight(450), fontSize = 16.sp, lineHeight = 23.sp, color = cs.onSurface)
            Box(
                Modifier.padding(top = 16.dp).fillMaxWidth().clip(RoundedCornerShape(20.dp)).background(cs.surfaceContainerHighest)
                    // A tap anywhere in the box writes, not only on the line itself.
                    .pointerInput(Unit) { detectTapGestures { runCatching { focus.requestFocus() } } }
                    .padding(horizontal = 16.dp, vertical = 14.dp),
            ) {
                if (draft.isEmpty()) Text(stringResource(R.string.photostory_hint), style = style.copy(color = cs.onSurfaceVariant.copy(alpha = 0.7f)))
                NameLine(
                    draft, { draft = it; error = null }, NameLimit.PhotoStory, room, style,
                    Modifier.fillMaxWidth().heightIn(min = 69.dp, max = 184.dp).focusRequester(focus),
                    enabled = !busy, singleLine = false,
                    keyboardOptions = KeyboardOptions(capitalization = KeyboardCapitalization.Sentences),
                )
            }
            NameNote(room, NameLimit.PhotoStory)
            AnimatedVisibility(error != null, enter = expandVertically() + fadeIn(), exit = shrinkVertically() + fadeOut()) {
                Text(error.orEmpty(), style = TextStyle(fontFamily = Inter, fontWeight = FontWeight(600), fontSize = 13.5.sp, color = cs.error), modifier = Modifier.padding(start = 6.dp, top = 8.dp))
            }
            val away = before.isNotEmpty() && draft.isBlank()
            MainButton(
                stringResource(if (away) R.string.photostory_remove else R.string.home_save),
                {
                    busy = true; error = null
                    scope.launch {
                        runCatching { SocialRemote.saveCaption(trip, photo.id, draft) }
                            .onSuccess { PhotoStories.keep(photo, it); haptics(Haptic.Confirm); sheet.close() }
                            .onFailure { error = Lang.text(R.string.summary_save_failed); busy = false }
                    }
                },
                Modifier.padding(top = 18.dp).fillMaxWidth(), busy = busy, enabled = draft.trim() != before, danger = away,
            )
        }
    }
}
