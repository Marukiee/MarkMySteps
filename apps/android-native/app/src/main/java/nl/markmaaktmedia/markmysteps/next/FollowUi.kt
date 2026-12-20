package nl.markmaaktmedia.markmysteps.next

import android.Manifest
import android.content.ClipboardManager
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.os.Build
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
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
import androidx.compose.foundation.layout.windowInsetsBottomHeight
import androidx.compose.foundation.layout.navigationBars
import androidx.compose.foundation.layout.windowInsetsTopHeight
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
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
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.pluralStringResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import kotlinx.coroutines.launch
import kotlinx.coroutines.flow.first

/*
 * The screens of following a trip without an account (docs/VOLGEN.md): the flow a link starts, the sheet for
 * pasting a link, the question for the guest's name, the password of a link, the menu on a followed trip's page
 * and its read-only plan. The row on the home page lives in HomeNew.kt next to the cards it reuses.
 */

/** A secondary button next to a primary one: the app's lively tonal pair (cs.button on cs.onButton), never pale grey. */
@Composable
fun TonalButton(label: String, onClick: () -> Unit, modifier: Modifier = Modifier, height: androidx.compose.ui.unit.Dp = 50.dp) {
    val cs = MaterialTheme.colorScheme
    androidx.compose.material3.FilledTonalButton(
        onClick = onClick, shapes = androidx.compose.material3.ButtonDefaults.shapes(), modifier = modifier.height(height),
        colors = tonalButtonColors(),
    ) { Text(label, style = TextStyle(fontFamily = Outfit, fontWeight = FontWeight(600), fontSize = 15.sp)) }
}

/** Sends the link of a followed trip to another app. */
fun shareLink(context: Context, url: String) {
    val send = Intent(Intent.ACTION_SEND).setType("text/plain").putExtra(Intent.EXTRA_TEXT, url)
    runCatching { context.startActivity(Intent.createChooser(send, null).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)) }
}

/** The ⋯ of a followed trip's page: send its link on, or stop following (the card on the home page folds away). */
@Composable
fun FollowTripMenu(tripId: String, expanded: Boolean, onDismiss: () -> Unit, onStopped: () -> Unit) {
    val context = LocalContext.current
    val key = FollowIds.parse(tripId)?.first
    val url = key?.let { FollowStore.find(it)?.url }
    AppMenu(expanded, onDismiss, groups = listOf(listOfNotNull(
        url?.let { MenuEntry(stringResource(R.string.follow_share), Glyphs.share) { shareLink(context, it) } },
        key?.let { MenuEntry(stringResource(R.string.follow_stop), Glyphs.signOut, danger = true) { FollowStore.unfollow(it); onStopped() } },
    )))
}

/** The stops of a followed trip, as the planner has them but only to read: no stepper, no swipe, no adding. */
@Composable
fun FollowPlan(trip: Trip) {
    val cs = MaterialTheme.colorScheme
    Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
        trip.stops.forEachIndexed { i, stop ->
            Column(Modifier.fillMaxWidth().clip(RoundedCornerShape(26.dp)).background(cs.surfaceContainerLow).padding(12.dp)) {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Box(Modifier.size(34.dp).clip(CircleShape).background(trip.color), contentAlignment = Alignment.Center) {
                        Text("${i + 1}", style = TextStyle(fontFamily = Outfit, fontWeight = FontWeight(700), fontSize = 14.sp, color = androidx.compose.ui.graphics.Color.White))
                    }
                    Column(Modifier.weight(1f).padding(horizontal = 12.dp)) {
                        Row(verticalAlignment = Alignment.CenterVertically) {
                            FlagIcon(stop.flag, 14.dp, Modifier.padding(end = 8.dp))
                            Text(stop.name, maxLines = 2, overflow = TextOverflow.Ellipsis, style = TextStyle(fontFamily = Outfit, fontWeight = FontWeight(600), fontSize = 17.sp, lineHeight = 21.sp, color = cs.onSurface))
                        }
                        Text(stop.dates, style = TextStyle(fontFamily = Inter, fontWeight = FontWeight(500), fontSize = 13.sp, color = cs.onSurfaceVariant), modifier = Modifier.padding(top = 2.dp))
                    }
                    if (stop.nights > 0) Text(
                        pluralStringResource(R.plurals.nights_count, stop.nights, stop.nights),
                        style = TextStyle(fontFamily = Outfit, fontWeight = FontWeight(600), fontSize = 13.5.sp, color = cs.onButton),
                        modifier = Modifier.clip(CircleShape).background(cs.button).padding(horizontal = 12.dp, vertical = 6.dp),
                    )
                }
                stop.dayTrips.forEach { dt ->
                    Row(Modifier.padding(top = 8.dp).fillMaxWidth().clip(RoundedCornerShape(18.dp)).background(cs.surfaceContainer).padding(horizontal = 14.dp, vertical = 10.dp), verticalAlignment = Alignment.CenterVertically) {
                        FlagIcon(dt.flag, 13.dp, Modifier.padding(end = 8.dp))
                        Text(dt.name, maxLines = 1, overflow = TextOverflow.Ellipsis, style = TextStyle(fontFamily = Outfit, fontWeight = FontWeight(600), fontSize = 15.sp, color = cs.onSurface))
                    }
                }
            }
        }
    }
}

/** Asks for the name a guest comments under, once, when a comment or a like needs it (GuestName.ensure waits for this). */
@Composable
fun GuestNameHost() {
    val ask = GuestName.request ?: return
    var name by remember(ask) { mutableStateOf(FollowStore.guestName) }
    // The name chosen, handed over once the panel has slid away; a swipe, back or a tap beside it hands over none.
    var chosen by remember(ask) { mutableStateOf<String?>(null) }
    val cs = MaterialTheme.colorScheme
    // A small floating panel just above the keyboard, as Reis volgen (Mark), not a dialog.
    AppSheet(onDismiss = { GuestName.answer(chosen) }, floating = true) {
        val sheet = this
        val ok = { if (name.isNotBlank()) { chosen = name; sheet.close() } }
        Column(Modifier.padding(horizontal = 20.dp)) {
            Text(stringResource(R.string.follow_name_title), style = TextStyle(fontFamily = Outfit, fontWeight = FontWeight(650), fontSize = 26.sp, color = cs.onSurface))
            Spacer(Modifier.height(16.dp))
            FormField(stringResource(R.string.follow_name_field), name, { name = it }, capitalize = true, done = ok, limit = NameLimit.Guest)
            Row(Modifier.padding(top = 18.dp).fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                TonalButton(stringResource(R.string.forms_cancel), { sheet.close() }, Modifier.weight(1f))
                MainButton(stringResource(R.string.follow_name_ok), ok, Modifier.weight(1f), enabled = name.isNotBlank())
            }
        }
    }
}

/** "Reis volgen": a field for the link (filled in when the clipboard holds one) and Volgen. */
@Composable
fun FollowPasteSheet(onDismiss: () -> Unit, onLink: (FollowLink) -> Unit) {
    val cs = MaterialTheme.colorScheme
    val context = LocalContext.current
    var text by remember {
        val clip = runCatching { context.getSystemService(ClipboardManager::class.java)?.primaryClip?.takeIf { it.itemCount > 0 }?.getItemAt(0)?.text?.toString() }.getOrNull()
        mutableStateOf(clip?.takeIf { FollowLink.parse(it) != null }.orEmpty())
    }
    var error by remember { mutableStateOf(false) }
    AppSheet(onDismiss = onDismiss, floating = true) {
        val sheet = this
        Column(Modifier.padding(horizontal = 20.dp).verticalScroll(rememberScrollState())) {
            Text(stringResource(R.string.follow_button), style = TextStyle(fontFamily = Outfit, fontWeight = FontWeight(650), fontSize = 26.sp, color = cs.onSurface))
            Spacer(Modifier.height(16.dp))
            val go = {
                val link = FollowLink.parse(text)
                if (link == null) error = true else { onLink(link); sheet.close() }
            }
            FormField(
                stringResource(R.string.follow_field), text, { text = it; error = false }, hint = "https://", type = androidx.compose.ui.text.input.KeyboardType.Uri, done = go,
                support = if (error) stringResource(R.string.follow_not_trip) else null, supportError = true,
            )
            MainButton(stringResource(R.string.follow_go), go, Modifier.padding(top = 18.dp).fillMaxWidth(), enabled = text.isNotBlank())
        }
    }
}

/** Whether a link leads to a trip you are on yourself, which is opened and never followed. */
object FollowOwn {
    /** Your own trip behind [link], or null. With [wait] it first waits for your trips when they are still on their way. */
    suspend fun trip(link: FollowLink, info: FollowBackend.Info, wait: Boolean = false): Trip? {
        val mine = Api.base.trimEnd('/')
        val here = link.base.equals(mine, ignoreCase = true) || FollowLink.home(link, info.server).base.equals(mine, ignoreCase = true)
        if (!here || !Api.signedIn || LocalMode.on) return null
        if (wait) kotlinx.coroutines.withTimeoutOrNull(8_000) { androidx.compose.runtime.snapshotFlow { Data.live && !Data.loading }.first { it } }
        return Data.all.firstOrNull { it.remoteId != null && it.title == info.title }
    }
}

/**
 * You copied the link of a trip somewhere else and came back: one button to follow it. The cross, a tap beside it and
 * the back gesture all say no, and that link is not asked about again. The name is known before this opens, so it says
 * which trip it is.
 */
@Composable
fun FollowClipSheet(link: FollowLink, title: String, onDismiss: () -> Unit, onFollow: () -> Unit) {
    val cs = MaterialTheme.colorScheme
    var yes by remember(link.key) { mutableStateOf(false) }
    AppSheet(onDismiss = { if (!yes) FollowStore.dismiss(link.key); onDismiss() }, floating = true) {
        val sheet = this
        // The floating panel keeps 20 under its content; two more and it is as far from the edge as at the sides.
        Column(Modifier.padding(start = PanelEdge, end = PanelEdge, bottom = 2.dp)) {
            val name = inSentence(title)
            val said = stringResource(R.string.follow_clip_which, name).replace("\u2026.", "\u2026") // a name that was cut at the end
            val line = androidx.compose.ui.text.buildAnnotatedString {
                append(said)
                val at = said.indexOf(name)
                if (at >= 0) addStyle(androidx.compose.ui.text.SpanStyle(color = cs.onSurface, fontWeight = FontWeight(600)), at, at + name.length)
            }
            PanelHead(stringResource(R.string.follow_clip_title), line.takeIf { title.isNotBlank() }, stringResource(R.string.follow_clip_no), { sheet.close() })
            MainButton(stringResource(R.string.follow_go), { if (!yes) { yes = true; onFollow(); sheet.close() } }, Modifier.padding(top = 18.dp).fillMaxWidth())
        }
    }
}

/** A followed trip whose link wants its password again: asked here, then the trip opens. */
@Composable
fun FollowPasswordSheet(key: String, onDismiss: () -> Unit, onOpened: () -> Unit) {
    val cs = MaterialTheme.colorScheme
    val scope = rememberCoroutineScope()
    var password by remember { mutableStateOf("") }
    var busy by remember { mutableStateOf(false) }
    var error by remember { mutableStateOf<String?>(null) }
    AppSheet(onDismiss = onDismiss, floating = true) {
        val sheet = this
        Column(Modifier.padding(horizontal = 20.dp).verticalScroll(rememberScrollState())) {
            Text(stringResource(R.string.follow_pw_title), style = TextStyle(fontFamily = Outfit, fontWeight = FontWeight(650), fontSize = 26.sp, color = cs.onSurface))
            Spacer(Modifier.height(16.dp))
            val go = {
                if (!busy && password.isNotEmpty()) {
                    busy = true; error = null
                    scope.launch {
                        runCatching { FollowBackend.unlock(key, password) }
                            .onSuccess { onOpened(); sheet.close() }
                            .onFailure { error = (it as? Api.Failure)?.message ?: Lang.text(R.string.common_failed) }
                        busy = false
                    }
                }
            }
            FormField(stringResource(R.string.follow_pw_field), password, { password = it; error = null }, secret = true, done = go, support = error, supportError = true)
            MainButton(stringResource(R.string.follow_pw_open), go, Modifier.padding(top = 18.dp).fillMaxWidth(), busy = busy, enabled = password.isNotEmpty())
        }
    }
}

/**
 * A trip link opened in the app (docs/VOLGEN.md section 4), in place of the old page that sent you to the website:
 * a trip of your own server opens as it is; one you follow already opens; otherwise the link is read (its title,
 * a password when it has one), a session and the trip are fetched, the follow is kept, and the trip opens.
 */
@Composable
fun FollowFlowPage(link: FollowLink, onBack: () -> Unit, onOpenTrip: (Trip) -> Unit) {
    val cs = MaterialTheme.colorScheme
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    val haptics = rememberHaptics()
    // loading, password (asked), gone (the link no longer works) or failed (no connection and the like)
    var state by remember { mutableStateOf("loading") }
    var failure by remember { mutableStateOf<String?>(null) }
    var info by remember { mutableStateOf<FollowBackend.Info?>(null) }
    var password by remember { mutableStateOf("") }
    var busy by remember { mutableStateOf(false) }
    var attempt by remember { mutableStateOf(0) }
    // After the very first follow: one question about notifications, then the trip opens.
    var askNotify by remember { mutableStateOf<Trip?>(null) }
    val permission = rememberLauncherForActivityResult(ActivityResultContracts.RequestPermission()) {
        askNotify?.let { t -> askNotify = null; onOpenTrip(t) }
    }
    fun finish(record: FollowRecord, first: Boolean) {
        val trip = FollowStore.trip(FollowIds.tripId(record.key)) ?: return
        val needsAsking = first && !FollowStore.askedNotifications && Build.VERSION.SDK_INT >= 33 &&
            context.checkSelfPermission(Manifest.permission.POST_NOTIFICATIONS) != PackageManager.PERMISSION_GRANTED
        if (needsAsking) { FollowStore.askedNotifications = true; askNotify = trip } else onOpenTrip(trip)
    }
    fun follow(hasPassword: Boolean, typed: String?) {
        busy = true; failure = null
        scope.launch {
            val first = FollowStore.items.isEmpty()
            runCatching { FollowBackend.follow(link, hasPassword, typed) }
                .onSuccess { haptics(Haptic.Confirm); finish(it, first) }
                .onFailure { e ->
                    val f = e as? Api.Failure
                    when {
                        f?.status == 404 -> state = "gone"
                        f?.status == 401 && hasPassword -> { state = "password"; failure = f.message }
                        else -> { state = "failed"; failure = f?.message ?: Lang.text(R.string.common_failed) }
                    }
                }
            busy = false
        }
    }
    LaunchedEffect(link.key, attempt) {
        state = "loading"; failure = null
        val ready = { r: FollowRecord? -> r != null && !r.gone && !r.needsPassword }
        val first = FollowStore.find(link.key)
        if (ready(first)) { FollowStore.trip(FollowIds.tripId(first!!.key))?.let { onOpenTrip(it); return@LaunchedEffect } }
        val read = runCatching { FollowBackend.info(link) }
        val i = read.getOrNull()
        if (i == null) {
            val f = read.exceptionOrNull() as? Api.Failure
            if (f?.status == 404) state = "gone" else { state = "failed"; failure = f?.message ?: Lang.text(R.string.common_failed) }
            return@LaunchedEffect
        }
        // The same trip through another address of its server (markmysteps.nl or reis...) is the same follow.
        val home = FollowLink.home(link, i.server)
        val known = FollowStore.find(home.key) ?: first
        if (home.key != link.key && ready(known)) { FollowStore.trip(FollowIds.tripId(known!!.key))?.let { onOpenTrip(it); return@LaunchedEffect } }
        // A trip of your own server that you are on: it opens as one of yours, not as a follow.
        FollowOwn.trip(link, i)?.let { onOpenTrip(it); return@LaunchedEffect }
        info = i
        if (i.hasPassword && (known == null || known.needsPassword || FollowStore.password(home.key) == null)) state = "password"
        else follow(i.hasPassword, FollowStore.password(home.key))
    }
    Column(Modifier.fillMaxSize().background(cs.background).imePadding().verticalScroll(rememberScrollState()).padding(horizontal = 20.dp)) {
        Spacer(Modifier.windowInsetsTopHeight(WindowInsets.statusBars))
        Box(Modifier.padding(top = 8.dp).size(48.dp).clip(CircleShape).background(cs.button).clickable { haptics(Haptic.Tap); onBack() }, contentAlignment = Alignment.Center) {
            LineIcon(listOf(P("M19 12H5"), P("m12 19-7-7 7-7")), cs.onButton, size = 22.dp, stroke = 2.2f)
        }
        val motion = MaterialTheme.motionScheme
        AnimatedContent(
            state,
            transitionSpec = { (fadeIn(motion.defaultEffectsSpec()) + scaleIn(motion.defaultSpatialSpec(), initialScale = 0.96f)) togetherWith fadeOut(motion.fastEffectsSpec()) },
            label = "follow",
        ) { which ->
            Column(Modifier.fillMaxWidth().padding(top = 56.dp), horizontalAlignment = Alignment.CenterHorizontally) {
                val lost = which == "gone" || which == "failed"
                Box(Modifier.size(84.dp).clip(CircleShape).background(if (lost) cs.surfaceContainerHigh else cs.primaryContainer), contentAlignment = Alignment.Center) {
                    LineIcon(if (which == "password") Glyphs.lock else if (lost) Glyphs.compass else Glyphs.globe, if (lost) cs.onSurfaceVariant else cs.onPrimaryContainer, size = 38.dp, stroke = 1.9f)
                }
                when (which) {
                    "loading" -> {
                        Placeholder(Modifier.padding(top = 20.dp).size(width = 220.dp, height = 28.dp).clip(CircleShape))
                        Placeholder(Modifier.padding(top = 12.dp).size(width = 140.dp, height = 18.dp).clip(CircleShape))
                    }
                    "password" -> {
                        Text(stringResource(R.string.follow_pw_title), textAlign = TextAlign.Center, style = TextStyle(fontFamily = Outfit, fontWeight = FontWeight(650), fontSize = 26.sp, color = cs.onSurface), modifier = Modifier.padding(top = 20.dp))
                        info?.title?.takeIf { it.isNotBlank() }?.let { Text(it, maxLines = 2, overflow = TextOverflow.Ellipsis, textAlign = TextAlign.Center, style = TextStyle(fontFamily = Inter, fontWeight = FontWeight(500), fontSize = 15.sp, lineHeight = 22.sp, color = cs.onSurfaceVariant), modifier = Modifier.padding(top = 10.dp).widthIn(max = 340.dp)) }
                        val go = { if (!busy && password.isNotEmpty()) follow(true, password) }
                        Column(Modifier.padding(top = 22.dp).fillMaxWidth()) {
                            FormField(stringResource(R.string.follow_pw_field), password, { password = it; failure = null }, secret = true, done = go, support = failure, supportError = true)
                        }
                        MainButton(stringResource(R.string.follow_pw_open), go, Modifier.padding(top = 18.dp).fillMaxWidth(), busy = busy, enabled = password.isNotEmpty())
                    }
                    "gone" -> {
                        Text(stringResource(R.string.follow_gone), textAlign = TextAlign.Center, style = TextStyle(fontFamily = Outfit, fontWeight = FontWeight(650), fontSize = 26.sp, color = cs.onSurface), modifier = Modifier.padding(top = 20.dp))
                        MainButton(stringResource(R.string.access_to_my_trips), onBack, Modifier.padding(top = 24.dp))
                    }
                    else -> {
                        Text(failure ?: Lang.text(R.string.common_failed), textAlign = TextAlign.Center, style = TextStyle(fontFamily = Outfit, fontWeight = FontWeight(650), fontSize = 22.sp, color = cs.onSurface), modifier = Modifier.padding(top = 20.dp).widthIn(max = 340.dp))
                        MainButton(stringResource(R.string.follow_go), { attempt++ }, Modifier.padding(top = 24.dp))
                    }
                }
            }
        }
        Spacer(Modifier.height(48.dp))
    }
    // A low panel as the others (Mark): the question on top, the cross says not now, one wide button turns them on. The
    // trip opens after either; after the button, once Android's own question is answered.
    askNotify?.let { t ->
        var asking by remember(t.id) { mutableStateOf(false) }
        AppSheet(onDismiss = { if (!asking) { askNotify = null; onOpenTrip(t) } }, floating = true) {
            val sheet = this
            Column(Modifier.padding(start = PanelEdge, end = PanelEdge, bottom = 2.dp)) {
                PanelHead(stringResource(R.string.follow_ask_notify), null, stringResource(R.string.follow_ask_no), { sheet.close() })
                MainButton(
                    stringResource(R.string.follow_ask_on),
                    { if (!asking) { asking = true; permission.launch(Manifest.permission.POST_NOTIFICATIONS) } },
                    Modifier.padding(top = 18.dp).fillMaxWidth(),
                )
            }
        }
    }
}
