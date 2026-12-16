package nl.markmaaktmedia.markmysteps.next

import android.net.Uri
import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.AnimatedVisibility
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
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBars
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.layout.windowInsetsTopHeight
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.compositeOver
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.SpanStyle
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.buildAnnotatedString
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.LineBreak
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import kotlinx.coroutines.launch
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.res.pluralStringResource
import androidx.activity.compose.PredictiveBackHandler
import androidx.compose.animation.core.MutableTransitionState
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.scaleOut
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.systemBarsPadding
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.draw.rotate
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics

/*
 * The ways into a trip from outside it: a trip you are not on (ask to look along), a link someone sent you
 * (a share link or a trip link, opened in the app), and the note that someone put you on trips.
 */

/** A link handed to the app (a share link or a trip link), waiting until the trips are there to open it. */
object DeepLink {
    var pending by mutableStateOf<Uri?>(null)

    /** The host the app answers links for besides your own server's: set at build time (local.properties linkHost). */
    var linkHost: String = ""

    /** What a link points at: a trip of your own server by its id; null for anything else (a share link is FollowLink's). */
    sealed interface Target {
        data class Trip(val id: String) : Target
    }

    fun parse(uri: Uri): Target? {
        val host = uri.host?.lowercase() ?: return null
        val own = runCatching { Uri.parse(Api.base).host?.lowercase() }.getOrNull()
        if (host != linkHost.lowercase() && host != own) return null
        val parts = uri.pathSegments.orEmpty()
        return when {
            parts.size >= 2 && parts[0] == "trips" && parts[1].matches(Regex("[0-9a-fA-F-]{36}")) -> Target.Trip(parts[1].lowercase())
            else -> null
        }
    }
}

/**
 * A trip of someone you travel with that you are not on: whose it is and when, and a way to ask to look along
 * with a line of your own; then that the request waits, or that it was turned down and may be asked again.
 * A trip the server will not tell you about at all is "Deze reis bestaat niet".
 */
@Composable
fun TripAccessPage(tripId: String, onBack: () -> Unit, onOpenTrip: (String) -> Unit) {
    val cs = MaterialTheme.colorScheme
    val scope = rememberCoroutineScope()
    val haptics = rememberHaptics()
    var preview by remember { mutableStateOf<SocialRemote.AccessPreview?>(null) }
    var gone by remember { mutableStateOf(false) }
    var message by remember { mutableStateOf("") }
    var asking by remember { mutableStateOf(false) }
    var error by remember { mutableStateOf<String?>(null) }
    var sent by remember { mutableStateOf(false) }
    HapticOn(error, Haptic.Reject)
    // A test looks at this page with a made-up trip (adb extra accessPreview); asking then sends nothing.
    val previewOnly = tripId == "preview"
    LaunchedEffect(tripId) {
        if (previewOnly) {
            val f = Data.all.flatMap { it.members }.firstOrNull { it.userId != Data.me?.id }
            preview = SocialRemote.AccessPreview("preview", "Weekend Rome", java.time.LocalDate.of(2026, 5, 14), java.time.LocalDate.of(2026, 5, 17), f?.userId ?: "", f?.name ?: "Sanne", f?.hasAvatar == true, "NONE")
            return@LaunchedEffect
        }
        runCatching { SocialRemote.access(tripId) }
            .onSuccess { p -> if (p.status == "MEMBER") onOpenTrip(p.tripId) else preview = p }
            .onFailure { gone = true }
    }
    Column(Modifier.fillMaxSize().background(cs.background).imePadding().verticalScroll(rememberScrollState()).padding(horizontal = 20.dp)) {
        Spacer(Modifier.windowInsetsTopHeight(WindowInsets.statusBars))
        Box(Modifier.padding(top = 8.dp).size(48.dp).clip(CircleShape).background(cs.button).clickable { haptics(Haptic.Tap); onBack() }, contentAlignment = Alignment.Center) {
            LineIcon(listOf(P("M19 12H5"), P("m12 19-7-7 7-7")), cs.onButton, size = 22.dp, stroke = 2.2f)
        }
        val motion = MaterialTheme.motionScheme
        AnimatedContent(
            when { gone -> "gone"; preview == null -> "wait"; else -> "trip" },
            transitionSpec = { (fadeIn(motion.defaultEffectsSpec()) + scaleIn(motion.defaultSpatialSpec(), initialScale = 0.96f)) togetherWith fadeOut(motion.fastEffectsSpec()) },
            label = "access",
        ) { state ->
            Column(Modifier.fillMaxWidth().padding(top = 56.dp), horizontalAlignment = Alignment.CenterHorizontally) {
                when (state) {
                    "gone" -> {
                        Glyph(Glyphs.compass, lost = true)
                        Text(stringResource(R.string.access_missing_title), textAlign = TextAlign.Center, style = TextStyle(fontFamily = Outfit, fontWeight = FontWeight(650), fontSize = 26.sp, color = cs.onSurface), modifier = Modifier.padding(top = 20.dp))
                        Note(stringResource(R.string.access_missing_body))
                        Button(onClick = onBack, shapes = ButtonDefaults.shapes(), modifier = Modifier.padding(top = 24.dp).height(50.dp)) {
                            Text(stringResource(R.string.access_to_my_trips), style = TextStyle(fontFamily = Outfit, fontWeight = FontWeight(600), fontSize = 15.sp))
                        }
                    }
                    "wait" -> {
                        // The page's own shapes while it is read: the lock, the title and the line under it.
                        Box(Modifier.size(84.dp).clip(CircleShape).background(cs.surfaceContainerHigh))
                        Placeholder(Modifier.padding(top = 20.dp).size(width = 220.dp, height = 28.dp).clip(CircleShape))
                        Placeholder(Modifier.padding(top = 12.dp).size(width = 140.dp, height = 18.dp).clip(CircleShape))
                    }
                    else -> preview?.let { p -> AccessBody(p, sent, message, { message = it.take(300) }, asking, error) {
                        asking = true; error = null
                        scope.launch {
                            runCatching { if (!previewOnly) SocialRemote.askAccess(p.tripId, message) }
                                .onSuccess { haptics(Haptic.Confirm); sent = true; preview = p.copy(status = "PENDING") }
                                .onFailure { error = (it as? Api.Failure)?.message ?: Lang.text(R.string.access_request_failed) }
                            asking = false
                        }
                    } }
                }
            }
        }
        Spacer(Modifier.height(48.dp))
    }
}

@Composable
private fun Glyph(icon: List<Shape24>, lost: Boolean = false) {
    val cs = MaterialTheme.colorScheme
    Box(Modifier.size(84.dp).clip(CircleShape).background(if (lost) cs.surfaceContainerHigh else cs.primaryContainer), contentAlignment = Alignment.Center) {
        LineIcon(icon, if (lost) cs.onSurfaceVariant else cs.onPrimaryContainer, size = 38.dp, stroke = 1.9f)
    }
}

@Composable
private fun Note(text: String) {
    Text(text, textAlign = TextAlign.Center, style = TextStyle(fontFamily = Inter, fontWeight = FontWeight(500), fontSize = 15.sp, lineHeight = 22.sp, color = MaterialTheme.colorScheme.onSurfaceVariant), modifier = Modifier.padding(top = 10.dp).widthIn(max = 340.dp))
}

@Composable
private fun AccessBody(p: SocialRemote.AccessPreview, sent: Boolean, message: String, onMessage: (String) -> Unit, asking: Boolean, error: String?, onAsk: () -> Unit) {
    val cs = MaterialTheme.colorScheme
    Glyph(Glyphs.lock)
    Text(p.title, textAlign = TextAlign.Center, maxLines = 2, overflow = TextOverflow.Ellipsis, style = TextStyle(fontFamily = Outfit, fontWeight = FontWeight(650), fontSize = 28.sp, lineHeight = 32.sp, color = cs.onSurface), modifier = Modifier.padding(top = 20.dp))
    if (p.start != null && p.end != null) Text(shortRange(p.start, p.end, year = true), style = TextStyle(fontFamily = Inter, fontWeight = FontWeight(500), fontSize = 15.sp, color = cs.onSurfaceVariant), modifier = Modifier.padding(top = 6.dp))
    Row(Modifier.padding(top = 16.dp).clip(CircleShape).background(cs.surfaceContainerLow).padding(start = 6.dp, end = 16.dp, top = 6.dp, bottom = 6.dp), verticalAlignment = Alignment.CenterVertically) {
        Avatar(p.ownerId, p.owner, p.ownerHasAvatar, personColor(p.ownerId), Modifier.size(34.dp))
        Text(buildAnnotatedString { append(stringResource(R.string.access_by)); pushStyle(SpanStyle(fontWeight = FontWeight(650), color = cs.onSurface)); append(p.owner); pop() },
            maxLines = 2, overflow = TextOverflow.Ellipsis, style = TextStyle(fontFamily = Inter, fontWeight = FontWeight(500), fontSize = 15.sp, color = cs.onSurfaceVariant), modifier = Modifier.padding(start = 10.dp))
    }
    val waiting = p.status == "PENDING"
    val denied = p.status == "DENIED" && !sent
    // Three states in one column, each replacing the last in place, so nothing above it moves.
    val motion = MaterialTheme.motionScheme
    AnimatedContent(if (waiting) "wait" else if (denied) "no" else "ask", transitionSpec = { fadeIn(motion.defaultEffectsSpec()) togetherWith fadeOut(motion.fastEffectsSpec()) }, label = "state") { state ->
        Column(Modifier.fillMaxWidth().padding(top = 22.dp), horizontalAlignment = Alignment.CenterHorizontally) {
            if (state == "wait") {
                Row(Modifier.clip(CircleShape).background(cs.secondaryContainer).padding(horizontal = 14.dp, vertical = 8.dp), verticalAlignment = Alignment.CenterVertically) {
                    LineIcon(Glyphs.hourglass, cs.onSecondaryContainer, size = 16.dp, stroke = 2f)
                    Text(stringResource(R.string.access_request_waiting, inSentence(p.owner)), style = TextStyle(fontFamily = Inter, fontWeight = FontWeight(600), fontSize = 14.5.sp, color = cs.onSecondaryContainer), modifier = Modifier.padding(start = 8.dp))
                }
                Note(stringResource(R.string.access_request_notice))
            } else {
                if (state == "no") Row(Modifier.padding(bottom = 6.dp).clip(CircleShape).background(cs.errorContainer).padding(horizontal = 14.dp, vertical = 8.dp), verticalAlignment = Alignment.CenterVertically) {
                    LineIcon(listOf(P("M6 6l12 12"), P("M18 6 6 18")), cs.onErrorContainer, size = 15.dp, stroke = 2.2f)
                    Text(stringResource(R.string.access_request_denied), style = TextStyle(fontFamily = Inter, fontWeight = FontWeight(600), fontSize = 13.5.sp, color = cs.onErrorContainer), modifier = Modifier.padding(start = 8.dp))
                }
                Note(stringResource(R.string.access_not_member, inSentence(p.owner)))
                Column(Modifier.padding(top = 20.dp).fillMaxWidth()) {
                    FormField(stringResource(R.string.access_message), message, onMessage, hint = stringResource(R.string.access_message_hint), capitalize = true, done = onAsk)
                }
                AnimatedVisibility(error != null, enter = expandVertically() + fadeIn(), exit = shrinkVertically() + fadeOut()) {
                    Text(error ?: "", style = TextStyle(fontFamily = Inter, fontWeight = FontWeight(600), fontSize = 14.sp, color = cs.error), modifier = Modifier.padding(top = 10.dp))
                }
                MainButton(if (asking) stringResource(R.string.access_sending) else stringResource(R.string.access_ask), onAsk, Modifier.padding(top = 18.dp).fillMaxWidth(), icon = Glyphs.send, busy = asking)
            }
        }
    }
}

/** Opens a page in a browser, never back in this app (which answers these links itself). */
fun openOutside(context: android.content.Context, url: String) {
    // Through the browser app itself (the selector), so a verified link can never come back here.
    val view = android.content.Intent(android.content.Intent.ACTION_VIEW, Uri.parse(url)).addCategory(android.content.Intent.CATEGORY_BROWSABLE).apply {
        selector = android.content.Intent.makeMainSelectorActivity(android.content.Intent.ACTION_MAIN, android.content.Intent.CATEGORY_APP_BROWSER)
    }
    runCatching { context.startActivity(view) }.onFailure {
        // No app marks itself as the browser: the plain link, which this app only answers when it is verified.
        runCatching { context.startActivity(android.content.Intent(android.content.Intent.ACTION_VIEW, Uri.parse(url))) }
    }
}

/**
 * The trip as its own card shows it, with the name and who asks on it: the cover, or (most trips before they start)
 * its colour with the compass in the corner. While the cover is on its way only the colour stands there, so the
 * compass never flashes by before a photo.
 */
@Composable
private fun InviteCover(inv: SocialRemote.Invite, alone: Boolean) {
    val base = inv.color ?: inviteColor(inv.id)
    val deep = Color(0xFF1B2440).copy(alpha = 0.55f).compositeOver(base)
    // null: still asking; true: there is a photo; false: the trip has none, or it cannot be had.
    val photo by produceState(if (inv.coverId == null) false else if (Photos.cached("${inv.coverId}/preview") != null) true else null as Boolean?, inv.coverId) {
        if (value == null) value = inv.coverId?.let { id -> runCatching { Photos.load(id, "preview") }.getOrNull() } != null
    }
    Box(Modifier.fillMaxWidth().heightIn(min = if (alone) 210.dp else 150.dp).clip(RoundedCornerShape(26.dp)).background(Brush.linearGradient(listOf(base, deep)))) {
        // Two boxes of their own: the cover keeps its size while what is drawn in it comes in.
        Box(Modifier.matchParentSize()) {
            androidx.compose.animation.AnimatedVisibility(photo == false, Modifier.align(Alignment.TopEnd), enter = fadeIn(), exit = fadeOut()) {
                LineIcon(Glyphs.compass, Color.White, size = 190.dp, stroke = 1.3f, modifier = Modifier.offset(x = 50.dp, y = (-26).dp).rotate(-12f).alpha(0.16f))
            }
            androidx.compose.animation.AnimatedVisibility(photo == true, Modifier.matchParentSize(), enter = fadeIn(), exit = fadeOut()) {
                inv.coverId?.let { RemotePhoto(it, Modifier.fillMaxSize(), size = "preview") }
            }
        }
        // Dark under the words only, so white reads on any photo and any trip colour.
        Box(Modifier.matchParentSize().background(Brush.verticalGradient(0.3f to Color.Transparent, 1f to Color(0xC010151B))))
        Column(Modifier.align(Alignment.BottomStart).fillMaxWidth().padding(18.dp)) {
            Text(
                inv.title, maxLines = 2, overflow = TextOverflow.Ellipsis,
                style = TextStyle(fontFamily = Outfit, fontWeight = FontWeight(600), fontSize = if (alone) 24.sp else 20.sp, lineHeight = if (alone) 28.sp else 24.sp, color = Color.White),
            )
            Text(
                stringResource(R.string.access_invite_by, inv.owner), maxLines = 1, overflow = TextOverflow.Ellipsis,
                style = TextStyle(fontFamily = Inter, fontWeight = FontWeight(500), fontSize = 14.sp, lineHeight = 18.sp, color = Color.White.copy(alpha = 0.85f)), modifier = Modifier.padding(top = 4.dp),
            )
        }
    }
}

/**
 * The trips you were invited to, each with Afwijzen and Meedoen. Being put on somebody's trip is an invitation: until
 * you join, the trip is not yours and nothing of yours (photos, route) goes into it. An answered row folds away
 * and the rest close up; joining the one trip you were asked to opens it. The cross keeps them for the next launch.
 * [preview] (adb extra invitePreview) shows it with your own trips and never sends anything.
 */
@Composable
fun InviteDialog(preview: Boolean, onOpenTrip: (String) -> Unit) {
    val cs = MaterialTheme.colorScheme
    val scope = rememberCoroutineScope()
    var invites by remember { mutableStateOf<List<SocialRemote.Invite>>(emptyList()) }
    var shown by remember { mutableStateOf(false) }
    var asked by remember { mutableIntStateOf(0) }
    val answered = remember { androidx.compose.runtime.mutableStateMapOf<String, Boolean>() }
    var busy by remember { mutableStateOf<String?>(null) }
    var failed by remember { mutableStateOf<String?>(null) }
    LaunchedEffect(Data.live) {
        if (!Data.live) return@LaunchedEffect
        invites = if (preview) Data.all.filter { it.remoteId != null }.take(2).map { SocialRemote.Invite(it.id, it.title, listOf("Sanne", "Joost")[it.title.length % 2], it.coverId, it.color) }
        else runCatching { SocialRemote.invites() }.getOrNull().orEmpty()
        asked = invites.size
        answered.clear()
        // The last answer leaves with the panel and keeps its hold on the buttons; the next invitations start afresh.
        busy = null; failed = null
        shown = invites.isNotEmpty()
    }
    if (!shown || invites.isEmpty()) return
    val panel = remember { MutableTransitionState(false) }.apply { targetState = targetState }
    LaunchedEffect(Unit) { panel.targetState = true }
    var closeThen by remember { mutableStateOf<(() -> Unit)?>(null) }
    fun close(then: (() -> Unit)? = null) { closeThen = then; panel.targetState = false }
    // Once the panel has played its way out it leaves, and the trip you joined opens.
    LaunchedEffect(panel.currentState, panel.isIdle) {
        if (panel.isIdle && !panel.currentState && !panel.targetState) { shown = false; closeThen?.invoke() }
    }
    fun answer(inv: SocialRemote.Invite, join: Boolean) {
        if (busy != null || answered.containsKey(inv.id)) return
        busy = inv.id; failed = null
        scope.launch {
            val ok = preview || runCatching { SocialRemote.answerInvite(inv.id, join) }.isSuccess
            if (!ok) { busy = null; failed = inv.id; return@launch }
            // Joined: the trip belongs on the list, and on the page it opens on.
            if (join && !preview) runCatching { Data.load() }
            if (invites.count { !answered.containsKey(it.id) } == 1) {
                // The last one goes with the panel: folding it away first left a title over nothing.
                val only = inv.id.takeIf { join && asked == 1 && !preview }
                close { only?.let(onOpenTrip) }
            } else {
                answered[inv.id] = join
                busy = null
            }
        }
    }
    val motion = MaterialTheme.motionScheme
    var backT by remember { mutableFloatStateOf(0f) }
    Dialog(onDismissRequest = { close() }, properties = DialogProperties(usePlatformDefaultWidth = false, decorFitsSystemWindows = false)) {
        // The dimming is drawn here, so it goes with the panel and the finger; the window's own came on top of it.
        (androidx.compose.ui.platform.LocalView.current.parent as? androidx.compose.ui.window.DialogWindowProvider)?.window?.let { w -> androidx.compose.runtime.SideEffect { w.setDimAmount(0f) } }
        // Back follows the finger and closes it as the cross does.
        PredictiveBackHandler { events ->
            try { events.collect { backT = it.progress }; close() } catch (e: kotlin.coroutines.cancellation.CancellationException) { backT = 0f; throw e }
        }
        val dim by animateFloatAsState(if (panel.targetState) 0.55f else 0f, motion.defaultEffectsSpec(), label = "dim")
        val beside = remember { MutableInteractionSource() }
        Box(
            Modifier.fillMaxSize().background(Color.Black.copy(alpha = dim * (1f - backT * 0.5f))).clickable(beside, null) { close() }
                .systemBarsPadding().padding(12.dp),
            contentAlignment = Alignment.Center,
        ) {
            androidx.compose.animation.AnimatedVisibility(
                panel,
                enter = scaleIn(motion.defaultSpatialSpec(), initialScale = 0.9f) + fadeIn(motion.defaultEffectsSpec()),
                exit = scaleOut(motion.fastSpatialSpec(), targetScale = 0.92f) + fadeOut(motion.fastEffectsSpec()),
            ) {
                Column(
                    // As wide as the floating panels, 12 dp from both edges: the platform's own width left the names little room (Mark).
                    Modifier.widthIn(max = 440.dp).fillMaxWidth().graphicsLayer { val k = 1f - 0.08f * backT; scaleX = k; scaleY = k }
                        .clip(RoundedCornerShape(32.dp)).background(cs.surfaceContainerLow).clickable(remember { MutableInteractionSource() }, null) {},
                ) {
                    // Later was a third answer in words under the two others; a cross in the corner says it better (Mark).
                    Row(Modifier.padding(start = InviteEdge, end = InviteEdge, top = InviteEdge, bottom = 18.dp)) {
                        Column(Modifier.weight(1f).padding(start = 4.dp, end = 12.dp)) {
                            Text(
                                pluralStringResource(R.plurals.access_invited, asked, asked),
                                style = TextStyle(fontFamily = Outfit, fontWeight = FontWeight(650), fontSize = 24.sp, lineHeight = 28.sp, color = cs.onSurface, lineBreak = LineBreak.Heading),
                            )
                            Text(
                                stringResource(R.string.access_invite_why),
                                style = TextStyle(fontFamily = Inter, fontWeight = FontWeight(500), fontSize = 14.sp, lineHeight = 19.sp, color = cs.onSurfaceVariant), modifier = Modifier.padding(top = 4.dp),
                            )
                        }
                        val later = stringResource(R.string.access_later)
                        Box(
                            Modifier.size(44.dp).clip(CircleShape).background(cs.surfaceContainerHighest).clickable(role = Role.Button) { close() }.semantics { contentDescription = later },
                            contentAlignment = Alignment.Center,
                        ) { LineIcon(listOf(P("M18 6 6 18"), P("m6 6 12 12")), cs.onSurface, size = 20.dp, stroke = 2.2f) }
                    }
                    // A long list scrolls under the head, so the cross stays in view.
                    Column(Modifier.fillMaxWidth().weight(1f, fill = false).verticalScroll(rememberScrollState()).padding(horizontal = InviteEdge)) {
                        invites.forEach { inv ->
                            androidx.compose.animation.AnimatedVisibility(
                                visible = !answered.containsKey(inv.id),
                                enter = androidx.compose.animation.EnterTransition.None,
                                exit = shrinkVertically(motion.defaultSpatialSpec()) + fadeOut(motion.fastEffectsSpec()),
                            ) {
                                // The room under it is part of it, so that folds away too.
                                Column(Modifier.fillMaxWidth().padding(bottom = InviteEdge)) {
                                    InviteCover(inv, alone = asked == 1)
                                    AnimatedVisibility(failed == inv.id, enter = expandVertically(motion.defaultSpatialSpec()) + fadeIn(), exit = shrinkVertically(motion.defaultSpatialSpec()) + fadeOut()) {
                                        Text(
                                            stringResource(R.string.access_invite_failed), modifier = Modifier.padding(start = 4.dp, top = 10.dp),
                                            style = TextStyle(fontFamily = Inter, fontWeight = FontWeight(500), fontSize = 14.sp, color = cs.error),
                                        )
                                    }
                                    // While its answer is on its way the two go quiet together and stay so as it folds away: switched off they
                                    // turned grey and back to orange. A second tap does nothing ([answer]).
                                    val quiet by animateFloatAsState(if (busy == inv.id || answered.containsKey(inv.id)) 0.6f else 1f, motion.defaultEffectsSpec(), label = "quiet")
                                    Row(Modifier.padding(top = 12.dp).fillMaxWidth().graphicsLayer { alpha = quiet }, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                                        val words = TextStyle(fontFamily = Outfit, fontWeight = FontWeight(600), fontSize = 16.sp)
                                        // Words without a tint behind them, so Meedoen is the one button (Mark).
                                        TextButton(
                                            onClick = { answer(inv, false) }, shapes = ButtonDefaults.shapes(), modifier = Modifier.heightIn(min = 50.dp),
                                            colors = ButtonDefaults.textButtonColors(contentColor = cs.onSurfaceVariant), contentPadding = PaddingValues(horizontal = 28.dp),
                                        ) {
                                            Text(stringResource(R.string.access_invite_decline), style = words)
                                        }
                                        Button(onClick = { answer(inv, true) }, shapes = ButtonDefaults.shapes(), modifier = Modifier.weight(1f).heightIn(min = 50.dp)) {
                                            Text(stringResource(R.string.access_invite_join), style = words)
                                        }
                                    }
                                }
                            }
                        }
                    }
                }
            }
        }
    }
}

/** For a trip without a colour of its own: one of the app's, always the same for one trip, as the iPhone. */
internal fun inviteColor(id: String): Color = InviteColors[id.encodeToByteArray().fold(0) { sum, b -> (sum * 31 + (b.toInt() and 0xFF)) and 0xFFFF } % InviteColors.size]
private val InviteColors = listOf(Color(0xFF2BB6A8), Color(0xFFD08A2A), Color(0xFF7A5BD6), Color(0xFF5B8DEF), Color(0xFFC9772E))

/** The room around the cross, at the sides and under Meedoen: the same everywhere. */
private val InviteEdge = 22.dp

/**
 * After an admin reset: "Je gebruikt nog een tijdelijk wachtwoord", on the home page until you chose your own,
 * a tap opens your account where the password is changed. Never dismissable: the point is to change it.
 */
@Composable
fun TempPasswordBar(visible: Boolean, onOpen: () -> Unit, modifier: Modifier = Modifier) {
    val cs = MaterialTheme.colorScheme
    val haptics = rememberHaptics()
    AnimatedVisibility(visible, modifier = modifier, enter = fadeIn(MaterialTheme.motionScheme.defaultEffectsSpec()) + expandVertically(MaterialTheme.motionScheme.defaultSpatialSpec()), exit = fadeOut() + shrinkVertically()) {
        Row(
            Modifier.fillMaxWidth().clip(RoundedCornerShape(24.dp)).background(cs.errorContainer).clickable { haptics(Haptic.Tap); onOpen() }.padding(start = 16.dp, end = 12.dp, top = 14.dp, bottom = 14.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            LineIcon(Glyphs.lock, cs.onErrorContainer, size = 22.dp, stroke = 2f)
            Text(
                buildAnnotatedString {
                    append(stringResource(R.string.access_temp_password))
                    pushStyle(SpanStyle(fontWeight = FontWeight(700))); append(stringResource(R.string.access_account)); pop(); append(".")
                },
                style = TextStyle(fontFamily = Inter, fontWeight = FontWeight(500), fontSize = 14.sp, lineHeight = 20.sp, color = cs.onErrorContainer),
                modifier = Modifier.weight(1f).padding(horizontal = 12.dp),
            )
            LineIcon(Glyphs.chevronRight, cs.onErrorContainer, size = 18.dp, stroke = 2.2f)
        }
    }
}
