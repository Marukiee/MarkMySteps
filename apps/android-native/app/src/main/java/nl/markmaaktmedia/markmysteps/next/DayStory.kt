package nl.markmaaktmedia.markmysteps.next

import androidx.compose.ui.graphics.luminance
import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.SizeTransform
import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.animateContentSize
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.expandVertically
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.scaleIn
import androidx.compose.animation.shrinkVertically
import androidx.compose.animation.togetherWith
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.ui.layout.layout
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.KeyboardCapitalization
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import kotlinx.coroutines.launch
import androidx.compose.ui.res.stringResource

/*
 * The talk around a trip, as on the web: each day's stories (yours to write, change and remove, the others'
 * to read; no likes or comments on the story, Mark), and on the photo tiles how many people reacted and
 * how many wrote something.
 */

/** Who may write stories on a trip, with a day or with a photo: the organiser and the companions, not guests or followers. */
fun canWriteStories(trip: Trip): Boolean {
    val me = Data.me?.id
    return !FollowIds.isFollow(trip.id) && trip.remoteId != null && me != null && (trip.ownerId == me || trip.members.any { it.userId == me && it.role != "GUEST" })
}

/** The trip's stories, comments and reactions, read once by the trip page and shared by the timeline. */
class TripTalk(val trip: Trip) {
    private val stories = mutableStateOf(TripKeep.opened(trip.id).notes.orEmpty())
    /** The day stories: what the page showed last at once, and what changes here is what the next opening starts on. */
    var notes: List<SocialRemote.DayNote>
        get() = stories.value
        set(list) { stories.value = list; TripKeep.opened(trip.id).notes = list }
    var comments by mutableStateOf<List<SocialRemote.Comment>>(emptyList())
    var reactions by mutableStateOf(Remote.Reactions(emptyMap(), emptyMap(), emptyMap()))

    suspend fun load() {
        if (trip.remoteId == null) return
        // First as they were read last, so a day with only a story does not push the rest down later (TripKeep.kt).
        if (TripKeep.opened(trip.id).notes == null) SocialRemote.keptNotes(trip)?.let { notes = it }
        runCatching { SocialRemote.notes(trip) }.getOrNull()?.let { notes = it }
        loadTalk()
    }

    /** Comments and reactions again, after the viewer (where most of them are made) closes. */
    suspend fun loadTalk() {
        if (trip.remoteId == null) return
        runCatching { SocialRemote.comments(trip) }.getOrNull()?.let { comments = it }
        runCatching { Remote.reactions(trip) }.getOrNull()?.let { reactions = it }
    }
}

private val ReactionEmoji = mapOf("heart" to "❤️", "laugh" to "😂", "wow" to "😮", "love" to "😍", "clap" to "👏")

/**
 * Top right on a photo tile, side by side: lines of text when it has a [story], the most given emoji with the total, and a speech bubble with how
 * many wrote something; a tap on that one goes straight to the conversation.
 */
@Composable
fun TileFlags(reactions: List<Pair<String, Int>>, comments: Int, onComments: () -> Unit, modifier: Modifier = Modifier, story: Boolean = false) {
    val total = reactions.sumOf { it.second }
    if (total <= 0 && comments <= 0 && !story) return
    val pill = Color.Black.copy(alpha = 0.5f)
    val style = TextStyle(fontFamily = Inter, fontWeight = FontWeight(650), fontSize = 11.5.sp, color = Color.White)
    Row(modifier.padding(6.dp), horizontalArrangement = Arrangement.spacedBy(4.dp), verticalAlignment = Alignment.CenterVertically) {
        // Somebody wrote a story with it: only to be seen, the tap opens the photo as ever.
        if (story) Box(Modifier.size(width = 26.dp, height = 22.dp).clip(CircleShape).background(pill), contentAlignment = Alignment.Center) {
            LineIcon(Glyphs.lines, Color.White, size = 12.dp, stroke = 2.4f)
        }
        if (total > 0) Row(Modifier.heightIn(min = 22.dp).clip(CircleShape).background(pill).padding(horizontal = 7.dp, vertical = 2.dp), verticalAlignment = Alignment.CenterVertically) {
            reactions.take(2).forEach { (kind, _) -> Text(ReactionEmoji[kind] ?: "", style = style.copy(fontSize = 11.sp)) }
            Text("$total", style = style, modifier = Modifier.padding(start = 3.dp))
        }
        if (comments > 0) {
            val haptics = rememberHaptics()
            Row(
                Modifier.heightIn(min = 22.dp).clip(CircleShape).background(pill).clickable { haptics(Haptic.Tap); onComments() }.padding(horizontal = 7.dp, vertical = 2.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                LineIcon(Glyphs.comment, Color.White, size = 12.dp, stroke = 2.2f)
                Text("$comments", style = style, modifier = Modifier.padding(start = 3.dp))
            }
        }
    }
}

/** The pencil beside a day's date that starts a story on a day without one. */
@Composable
fun WriteStoryButton(tone: androidx.compose.ui.graphics.Color? = null, onClick: () -> Unit) {
    val cs = MaterialTheme.colorScheme
    val haptics = rememberHaptics()
    // A light, lively tint with a deep pencil of the same colour, not a darker grey under a dark icon (Mark).
    val dark = cs.background.luminance() < 0.5f
    val (bg, fg) = if (tone != null) Vibe.pair(tone, dark) else cs.primaryContainer to cs.onPrimaryContainer
    Box(
        Modifier.padding(start = 8.dp).size(34.dp).clip(CircleShape).background(bg).clickable { haptics(Haptic.Tap); onClick() },
        contentAlignment = Alignment.Center,
    ) { LineIcon(Glyphs.pencil, fg, size = 16.dp, stroke = 2f) }
}

/**
 * A day's stories: the others' to read, yours with Bewerken and Verwijderen, and the box to write or change
 * yours. Changing between reading and writing morphs in place; nothing pops in.
 */
@Composable
fun DayStory(
    day: String, notes: List<SocialRemote.DayNote>, canEdit: Boolean, editing: Boolean,
    onEdit: () -> Unit, onDone: () -> Unit, onSave: suspend (String) -> Unit, onDelete: (SocialRemote.DayNote) -> Unit,
    modifier: Modifier = Modifier,
) {
    val cs = MaterialTheme.colorScheme
    val me = Data.me?.id
    val own = notes.firstOrNull { me != null && it.authorId == me }
    val others = notes.filter { it !== own }
    val motion = MaterialTheme.motionScheme
    Column(modifier.fillMaxWidth().animateContentSize(motion.defaultSpatialSpec()), verticalArrangement = Arrangement.spacedBy(8.dp)) {
        // No name under the story: whose trip it is, the page already says.
        others.forEach { n -> StoryCard(n.body, own = false) }
        AnimatedContent(
            editing to own?.body,
            transitionSpec = { (fadeIn(motion.defaultEffectsSpec()) + scaleIn(motion.defaultSpatialSpec(), initialScale = 0.97f)) togetherWith fadeOut(motion.fastEffectsSpec()) using SizeTransform(clip = false) },
            contentKey = { it.first },
            label = "story",
        ) { (writing, body) ->
            if (writing && canEdit) StoryEditor(day, body.orEmpty(), onCancel = onDone, onSave = onSave)
            else if (body != null && own != null) Column {
                StoryCard(body, own = true)
                if (canEdit) Row(Modifier.padding(top = 8.dp), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    SmallPill(stringResource(R.string.daystory_edit), Glyphs.pencil, cs.surfaceContainerHigh, cs.onSurface, onEdit)
                    SmallPill(stringResource(R.string.home_delete), Glyphs.trash, cs.errorContainer.copy(alpha = 0.55f), cs.error) { onDelete(own) }
                }
            } else Spacer(Modifier.size(0.dp))
        }
    }
}

@Composable
private fun StoryCard(body: String, own: Boolean) {
    val cs = MaterialTheme.colorScheme
    Box(Modifier.fillMaxWidth().clip(RoundedCornerShape(20.dp)).background(if (own) cs.secondaryContainer.copy(alpha = 0.55f) else cs.surfaceContainerLow).padding(start = 16.dp, end = 16.dp, top = 14.dp, bottom = 14.dp)) {
        // No loose quote mark in the corner (Mark: it stood oddly on the web too); the words alone.
        Text(body, style = TextStyle(fontFamily = Outfit, fontWeight = FontWeight(450), fontSize = 16.sp, lineHeight = 24.sp, color = cs.onSurface))
    }
}

@Composable
private fun SmallPill(label: String, icon: List<Shape24>, bg: Color, fg: Color, onClick: () -> Unit) {
    val haptics = rememberHaptics()
    Row(
        Modifier.clip(CircleShape).background(bg).clickable { haptics(Haptic.Tap); onClick() }.padding(start = 12.dp, end = 14.dp, top = 8.dp, bottom = 8.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        LineIcon(icon, fg, size = 15.dp, stroke = 2f)
        Text(label, style = TextStyle(fontFamily = Outfit, fontWeight = FontWeight(600), fontSize = 13.5.sp, color = fg), modifier = Modifier.padding(start = 6.dp))
    }
}

@Composable
private fun StoryEditor(day: String, start: String, onCancel: () -> Unit, onSave: suspend (String) -> Unit) {
    val cs = MaterialTheme.colorScheme
    val scope = rememberCoroutineScope()
    // Kept when the phone is turned: half a story is not lost.
    var draft by androidx.compose.runtime.saveable.rememberSaveable(day) { mutableStateOf(start) }
    var busy by remember { mutableStateOf(false) }
    var error by remember { mutableStateOf<String?>(null) }
    HapticOn(error, Haptic.Reject)
    val focus = remember { FocusRequester() }
    LaunchedEffect(Unit) { runCatching { focus.requestFocus() } }
    Column(Modifier.fillMaxWidth()) {
        Box(Modifier.fillMaxWidth().heightIn(min = 104.dp).clip(RoundedCornerShape(20.dp)).background(cs.surfaceContainerHighest).padding(16.dp)) {
            val text = TextStyle(fontFamily = Outfit, fontWeight = FontWeight(450), fontSize = 16.sp, lineHeight = 24.sp, color = cs.onSurface)
            if (draft.isEmpty()) Text(stringResource(R.string.daystory_write), style = text.copy(color = cs.onSurfaceVariant.copy(alpha = 0.7f)))
            BasicTextField(
                draft, { draft = it.take(8000) }, textStyle = text, cursorBrush = SolidColor(cs.primary),
                keyboardOptions = KeyboardOptions(capitalization = KeyboardCapitalization.Sentences),
                modifier = Modifier.fillMaxWidth().focusRequester(focus).clearOfKeyboard(room = 80.dp),
            )
        }
        AnimatedVisibility(error != null, enter = expandVertically() + fadeIn(), exit = shrinkVertically() + fadeOut()) {
            Text(error ?: "", style = TextStyle(fontFamily = Inter, fontWeight = FontWeight(600), fontSize = 13.5.sp, color = cs.error), modifier = Modifier.padding(top = 8.dp, start = 4.dp))
        }
        Row(Modifier.fillMaxWidth().padding(top = 10.dp), horizontalArrangement = Arrangement.spacedBy(8.dp, Alignment.End)) {
            val label = TextStyle(fontFamily = Outfit, fontWeight = FontWeight(600), fontSize = 15.sp)
            FilledTonalButton(colors = tonalButtonColors(), onClick = onCancel, shapes = ButtonDefaults.shapes()) { Text(stringResource(R.string.common_cancel), style = label) }
            Button(
                onClick = {
                    busy = true; error = null
                    scope.launch { runCatching { onSave(draft.trim()) }.onFailure { error = Lang.text(R.string.summary_save_failed) }; busy = false }
                },
                enabled = !busy && draft.isNotBlank(), shapes = ButtonDefaults.shapes(),
            ) {
                Box(Modifier.width(if (busy) 24.dp else 0.dp), contentAlignment = Alignment.CenterStart) {
                    if (busy) androidx.compose.material3.LoadingIndicator(Modifier.size(18.dp), color = cs.onPrimary)
                }
                Text(stringResource(R.string.home_save), style = label)
            }
        }
    }
}
