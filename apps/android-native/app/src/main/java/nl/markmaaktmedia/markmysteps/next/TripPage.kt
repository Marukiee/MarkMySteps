package nl.markmaaktmedia.markmysteps.next

import androidx.compose.animation.animateContentSize
import androidx.compose.animation.togetherWith
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.animateFloat
import androidx.compose.foundation.background
import androidx.compose.foundation.gestures.animateScrollBy
import androidx.compose.foundation.gestures.scrollBy
import androidx.compose.runtime.collectAsState
import androidx.compose.foundation.clickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.interaction.collectIsPressedAsState
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.isImeVisible
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.navigationBars
import androidx.compose.foundation.layout.ime
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBars
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.windowInsetsPadding
import androidx.compose.foundation.layout.windowInsetsBottomHeight
import androidx.compose.foundation.layout.windowInsetsTopHeight
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.ButtonGroupDefaults
import androidx.compose.material3.MaterialShapes
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.ToggleButton
import androidx.compose.material3.ToggleButtonDefaults
import androidx.compose.material3.ripple
import androidx.compose.material3.toShape
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.composed
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Shape
import androidx.compose.ui.graphics.compositeOver
import androidx.compose.ui.graphics.luminance
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.em
import androidx.compose.ui.unit.sp
import kotlin.math.max
import kotlinx.coroutines.launch
import kotlinx.coroutines.flow.first
import kotlin.math.roundToInt
import androidx.compose.ui.res.stringResource

/*
 * A trip, opened, in the Material 3 Expressive proposal. The map at the top is
 * the globe zoomed in on the trip for now; in the app it becomes MapLibre's
 * native map, with the same route and dot rules. Below it a sheet with the
 * name, the facts as one connected slab, the timeline or the photos, and the
 * stops numbered in Material shapes in the trip's colour.
 */

private val StopShapes = listOf(
    MaterialShapes.Cookie9Sided, MaterialShapes.Sunny, MaterialShapes.Clover4Leaf,
    MaterialShapes.Cookie6Sided, MaterialShapes.SoftBurst, MaterialShapes.Flower, MaterialShapes.Pentagon,
)

private fun Modifier.press(onClick: () -> Unit = {}): Modifier = composed {
    val source = remember { MutableInteractionSource() }
    val pressed by source.collectIsPressedAsState()
    val scale by animateFloatAsState(if (pressed) 0.96f else 1f, MaterialTheme.motionScheme.fastSpatialSpec(), label = "press")
    // A light tick under the finger on every tap, as Tandem and PixelPlayer do.
    val haptics = rememberHaptics()
    clickable(source, ripple(), onClick = { haptics(Haptic.Tap); onClick() }).graphicsLayer { scaleX = scale; scaleY = scale }
}

/**
 * A trip's page wears the colour of its cover (Mark): the app's tonal colour becomes a light tint of the cover with
 * a deep ink of the same hue, so its bar, buttons, figures and chips all belong to the photo.
 */
@Composable
fun TripPage(base: Trip, dark: Boolean, onBack: () -> Unit, startExtra: String? = null, onReach: (() -> Unit)? = null) {
    val cs = MaterialTheme.colorScheme
    val (t, i) = Vibe.pair(Vibe.toneOf(coverTone(base), base.color), cs.background.luminance() < 0.5f)
    val tint by androidx.compose.animation.animateColorAsState(t, MaterialTheme.motionScheme.slowEffectsSpec(), label = "coverTint")
    val ink by androidx.compose.animation.animateColorAsState(i, MaterialTheme.motionScheme.slowEffectsSpec(), label = "coverInk")
    MaterialTheme(
        colorScheme = cs.copy(primaryContainer = tint, onPrimaryContainer = ink),
        typography = MaterialTheme.typography, shapes = MaterialTheme.shapes, motionScheme = MaterialTheme.motionScheme,
    ) { TripPageBody(base, dark, onBack, startExtra, onReach) }
}

/** Shown under the tabs when the stops or the photos could not be read: the reason and a way to try again. */
@Composable
private fun StopsRetryBar(message: String, modifier: Modifier = Modifier, onRetry: () -> Unit) {
    val cs = MaterialTheme.colorScheme
    Row(
        modifier.fillMaxWidth().clip(RoundedCornerShape(18.dp)).background(cs.surfaceContainerHigh).padding(start = 16.dp, end = 8.dp, top = 8.dp, bottom = 8.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(12.dp),
    ) {
        LineIcon(Glyphs.wifiOff, cs.onSurfaceVariant, size = 20.dp, stroke = 1.8f)
        Text(message, modifier = Modifier.weight(1f), style = TextStyle(fontFamily = Inter, fontWeight = FontWeight(500), fontSize = 14.sp, color = cs.onSurface))
        // What the card is for, so the main orange: the pale tonal fill was as dark as the card around it (Mark).
        androidx.compose.material3.Button(onClick = onRetry) { Text(stringResource(R.string.trip_stops_retry), style = TextStyle(fontFamily = Outfit, fontWeight = FontWeight(600), fontSize = 14.sp)) }
    }
}

@Composable
private fun TripPageBody(base: Trip, dark: Boolean, onBack: () -> Unit, startExtra: String? = null, onReach: (() -> Unit)? = null) {
    val haptics = rememberHaptics()
    val cs = MaterialTheme.colorScheme
    val scope = androidx.compose.runtime.rememberCoroutineScope()
    // A trip you follow (FollowStore): read only, from its link's own server; no editing, settings, people or tracking.
    val following = FollowIds.isFollow(base.id)
    // A trip from the server brings its stops and photos in only when it is opened.
    // Read again once the route planner's writes have landed, so the timeline shows the change (PlannerSync); and
    // which reload of the whole app it was read for, so the planner starts over only after one of those.
    var readFor by remember { mutableIntStateOf(-1) }
    // A failed read is not an empty trip: the page says so and offers to try again (stopsTry).
    var stopsError by remember { androidx.compose.runtime.mutableStateOf<String?>(null) }
    var stopsTry by remember { mutableIntStateOf(0) }
    // Something could not be read for want of a connection: read again by itself once there is one.
    var missed by remember(base.id) { androidx.compose.runtime.mutableStateOf(false) }
    var again by remember(base.id) { mutableIntStateOf(0) }
    val mayTry = Offline.canTry(base.id)
    androidx.compose.runtime.LaunchedEffect(missed, mayTry) {
        if (missed && mayTry) {
            // Longer between two tries each time, up to half a minute.
            kotlinx.coroutines.delay((1_500L shl again.coerceAtMost(5)).coerceAtMost(30_000))
            again++; missed = false; stopsTry++
        }
    }
    // The link got another password while the trip is open: asked for at once, or when the photo or the big map over it
    // closes. The page used to go on with empty photos and say nothing.
    var askPassword by remember(base.id) { androidx.compose.runtime.mutableStateOf(false) }
    fun planned(p: TripKeep.Plan) = base.copy(stops = p.stops, outbound = p.outbound, back = p.back)
    // Opens on the stops as they were read last (TripKeep.kt), only to be seen: the planner still waits for the
    // server's own (stopsKnown), so nobody changes an old plan.
    val opened = remember(base.id) { TripKeep.opened(base.id) }
    val trip by androidx.compose.runtime.produceState(opened.plan?.let(::planned) ?: base, base.id, Data.version, PlannerSync.settled, stopsTry) {
        val version = Data.version
        if (base.remoteId != null) {
            if (readFor < 0 && opened.plan == null) Remote.keptStops(base)?.let { value = planned(it) }
            try {
                value = planned(Remote.stops(base))
                readFor = version
                stopsError = null
            } catch (e: kotlinx.coroutines.CancellationException) {
                throw e
            } catch (e: Exception) {
                android.util.Log.w("MmsStops", "stops of ${base.remoteId} not loaded", e)
                if ((e as? Api.Failure)?.status == 0) missed = true
                // The server's own words, or the connection; never a parser's English.
                stopsError = (e as? Api.Failure)?.message?.takeIf { it.isNotBlank() } ?: Lang.text(R.string.common_unreachable)
            }
        }
    }
    // Read once, also when there are none: a trip without stops comes back equal to [base], so comparing the two kept
    // its planner loading for good.
    val stopsKnown = base.remoteId == null || readFor >= 0
    // The planner's plan, kept while the timeline shows (Planner.kt). Built again only when the trip was read anew for
    // a reload of the app, never after the planner's own writes, so what you did stays as you left it.
    val plannerMemory = remember(base.id, if (base.remoteId == null) 0 else readFor) { PlannerMemory() }
    // The id of the photo open in the viewer: the tapped photo itself, never a position in a list.
    // Kept, with the one paged to ([openPhoto]): Android may stop the app in the background, or the phone is turned, and
    // coming back to a trip without the photo you were looking at felt like a crash (Mark).
    var viewing by androidx.compose.runtime.saveable.rememberSaveable { androidx.compose.runtime.mutableStateOf<String?>(null) }
    // A photo or a group tapped on the map: just those photos, paged through over the map; closing leaves the
    // map exactly where it was (it does not go to the timeline).
    var mapViewing by remember { androidx.compose.runtime.mutableStateOf<Pair<List<Media>, String>?>(null) }
    // Opened from a tile's speech bubble: the viewer starts on the comments.
    var viewingComments by remember { androidx.compose.runtime.mutableStateOf(false) }
    // The day stories, comments and reactions, shared by the timeline; read again once the viewer closes.
    val talk = remember(base.id) { TripTalk(base) }
    androidx.compose.runtime.LaunchedEffect(base.id, Data.version) { talk.load() }
    var viewedOnce by remember { androidx.compose.runtime.mutableStateOf(false) }
    androidx.compose.runtime.LaunchedEffect(viewing) { if (viewing != null) viewedOnce = true else if (viewedOnce) { viewingComments = false; talk.loadTalk() } }
    val marks = remember(base.id) { TimelineMarks() }
    var people by remember { androidx.compose.runtime.mutableStateOf(Data.peopleFor == base.id) }
    androidx.compose.runtime.LaunchedEffect(Unit) { if (Data.peopleFor == base.id) Data.peopleFor = null }
    // The photo book or the summary over the page (PhotoBook.kt, Summary.kt), from the people sheet.
    var extra by androidx.compose.runtime.saveable.rememberSaveable { androidx.compose.runtime.mutableStateOf(startExtra?.takeIf { it == "book" || it == "summary" || it == "posters" }) }
    var fromPeople by remember { androidx.compose.runtime.mutableStateOf<String?>(null) }
    var bigMap by remember { androidx.compose.runtime.mutableStateOf(false) }
    // The big map is full screen: the navigation bar on "Altijd" stays away from it (AppCore.kt).
    Chrome.Immersive(bigMap)
    val tiles = remember(base.id) { TileBounds() }
    var openPhoto by androidx.compose.runtime.saveable.rememberSaveable { androidx.compose.runtime.mutableStateOf<String?>(null) }
    remember { if (viewing != null) openPhoto?.let { viewing = it } }
    var mapSheet by remember { androidx.compose.runtime.mutableStateOf(false) }
    var followMenu by remember { androidx.compose.runtime.mutableStateOf(false) }
    // The trip's settings, a page that slides over this one (TripSettingsPage.kt).
    var tripSettings by remember { androidx.compose.runtime.mutableStateOf<Boolean?>(null) }
    // Why the photos could not be read, while there are none to show; Opnieuw asks for them again too (stopsTry).
    var photosError by remember(base.id) { androidx.compose.runtime.mutableStateOf<String?>(null) }
    // Whether the phone's own copy of the list has been looked for: until then no waiting blocks, it is only a moment.
    var looked by remember(base.id) { androidx.compose.runtime.mutableStateOf(opened.photos != null) }
    val media by androidx.compose.runtime.produceState(opened.photos, base.id, Data.version, DeviceMedia.version.intValue, stopsTry) {
        // A failed load is not "no photos": it tries again (the first call after a while can be slow on the
        // server), keeps what it already showed, and only an empty list from the server says there are none.
        if (base.remoteId != null) {
            // The photos this trip had last time (TripKeep.kt), at once and also without a connection; the server's
            // answer takes their place.
            if (value == null) Remote.keptMedia(base)?.let { value = it }
            looked = true
            var tries = 0
            while (true) {
                val got = runCatching { Remote.media(base) }
                got.getOrNull()?.let { value = it; photosError = null; return@produceState }
                // Only stopped because a new read took over: that one says how it went.
                (got.exceptionOrNull() as? kotlinx.coroutines.CancellationException)?.let { throw it }
                android.util.Log.w("MmsMedia", "photos of ${base.remoteId} not loaded (try ${tries + 1})", got.exceptionOrNull())
                val status = (got.exceptionOrNull() as? Api.Failure)?.status
                // A link that has ended or has another password now: its photos are not for this phone any more.
                if (following && (status == 401 || status == 404)) { TripKeep.forget(base.id); value = null }
                if (++tries >= 3) {
                    if (status == 0) missed = true
                    if (value == null) photosError = (got.exceptionOrNull() as? Api.Failure)?.message?.takeIf { it.isNotBlank() } ?: Lang.text(R.string.common_unreachable)
                    return@produceState
                }
                kotlinx.coroutines.delay(1_500L * tries)
            }
        }
    }
    val screenH = LocalConfiguration.current.screenHeightDp
    val mapH = (screenH * 0.46f).dp
    // Kept over a rebuild of the screen: turning the phone stays on the planner.
    var tab by androidx.compose.runtime.saveable.rememberSaveable { mutableIntStateOf(0) }
    // A followed trip: its title, cover and counts are read again, and what is there now counts as seen.
    androidx.compose.runtime.LaunchedEffect(base.id) { if (following) runCatching { Api.get("/api/trips/${base.id}") } }
    androidx.compose.runtime.LaunchedEffect(media) {
        val list = media ?: return@LaunchedEffect
        val key = FollowIds.parse(base.id)?.first ?: return@LaunchedEffect
        if (following) FollowStore.markSeen(key, list.size, list.maxOfOrNull { it.at }?.takeIf { it > 0 }?.let { java.time.Instant.ofEpochMilli(it).toString() })
    }
    val scroll = rememberScrollState()
    val host = remember(scroll) { TripPageHost(scroll) }
    val density = LocalDensity.current
    // To a day in the timeline. Up to three passes: each one lands where the day is now, until it is in place.
    suspend fun landOn(where: () -> Float?) {
        repeat(3) {
            val y = where() ?: return
            val by = y - with(density) { 120.dp.toPx() }
            if (kotlin.math.abs(by) < with(density) { 6.dp.toPx() }) return
            scroll.animateScrollBy(by)
        }
    }
    // Once the map has scrolled away, a bar with the trip's name takes its place under the buttons.
    val collapsed = scroll.value > with(density) { (mapH - 90.dp).toPx() }
    val bar by animateFloatAsState(if (collapsed) 1f else 0f, MaterialTheme.motionScheme.defaultEffectsSpec(), label = "bar")

    // ---- The map's own state, shared by the map in the page and the one full screen (MapData.kt) ----
    val context = androidx.compose.ui.platform.LocalContext.current
    // What the visit before this one had already shown, read before this one is written down; the same for as long as the
    // page is open, also when the phone is turned.
    val seenBefore = androidx.compose.runtime.saveable.rememberSaveable(base.id) { NewestSeen.get(context, base.id) ?: 0L }.takeIf { it > 0 }
    androidx.compose.runtime.LaunchedEffect(media) { media?.let { NewestSeen.raise(context, base.id, it) } }
    val mapState = remember(base.id) { TripMapState(base.remoteId) }
    val me = Data.me?.id
    val myRole = trip.members.firstOrNull { it.userId == me }?.role
    // A guest only looks: no drawing on the line, no points of their own, no blue dot of theirs on this trip.
    val canEdit = !following && trip.remoteId != null && me != null && (trip.ownerId == me || (myRole != null && myRole != "GUEST"))
    val trackingHere = Tracker.tripId != null && Tracker.tripId == trip.remoteId
    // Your own dot (and the button to it) only on a trip that is under way or being recorded, as the web.
    val ongoing = trip.ongoingDay != null || (Api.dryRun && MapDebug.ongoing)
    val showLocate = canEdit && (trackingHere || ongoing)
    var cameraInline by remember { androidx.compose.runtime.mutableStateOf<MapCamera?>(null) }
    var cameraBig by remember { androidx.compose.runtime.mutableStateOf<MapCamera?>(null) }
    var mapNote by remember { androidx.compose.runtime.mutableStateOf<Pair<String, Boolean>?>(null) }
    androidx.compose.runtime.LaunchedEffect(mapNote) { if (mapNote != null) { kotlinx.coroutines.delay(5000); mapNote = null } }
    var daySheet by remember { androidx.compose.runtime.mutableStateOf(false) }
    var lineAt by remember { androidx.compose.runtime.mutableStateOf<LonLat?>(null) }
    var trainFor by remember { androidx.compose.runtime.mutableStateOf<Pair<LonLat, Pair<String, String>?>?>(null) }
    var pointsFor by remember { androidx.compose.runtime.mutableStateOf<String?>(null) }
    var pickFor by remember { androidx.compose.runtime.mutableStateOf<((Remote.Place) -> Unit)?>(null) }
    androidx.compose.runtime.LaunchedEffect(canEdit) { if (canEdit && Api.dryRun && MapDebug.openPoints) { MapDebug.openPoints = false; kotlinx.coroutines.delay(800); pointsFor = trip.remoteId } }
    // Whose lines are on at first: the organiser's and your own (when you travel along), as the web; when neither
    // recorded anything, everyone's, so the map is never empty while there is a line to show.
    mapState.defaultUsers = { lines ->
        val wanted = setOfNotNull(trip.ownerId, me.takeIf { canEdit })
        val drawn = lines.filter { it.points.size >= 2 }.map { it.userId }.toSet()
        if (drawn.isNotEmpty() && drawn.none { it in wanted }) drawn else wanted
    }
    androidx.compose.runtime.LaunchedEffect(base.remoteId) { base.remoteId?.let { mapState.photoUsers = MapPhotosPref.get(it) } }
    androidx.compose.runtime.LaunchedEffect(base.remoteId, Data.version) {
        val id = base.remoteId ?: return@LaunchedEffect
        launch { runCatching { MapRemote.days(id) }.onSuccess { mapState.days = it } }
        mapState.reloadRoutes()
    }
    // Where the companions are: asked every 30 s while the page is in front, and only once for a trip long over.
    val lifecycleOwner = androidx.lifecycle.compose.LocalLifecycleOwner.current
    val lifeState by lifecycleOwner.lifecycle.currentStateFlow.collectAsState()
    val inFront = lifeState.isAtLeast(androidx.lifecycle.Lifecycle.State.RESUMED)
    androidx.compose.runtime.LaunchedEffect(base.remoteId, inFront) {
        val id = base.remoteId ?: return@LaunchedEffect
        // Where companions are is not shared on a link.
        if (!inFront || following) return@LaunchedEffect
        while (true) {
            runCatching { MapRemote.live(id) }.onSuccess { mapState.live = it }
            // Test mode only: a companion at the last stop, to see a face on the map without a trip under way. It
            // waits for the stops (they come in after the page opens), else the loop below ended before there was one.
            if (Api.dryRun && MapDebug.fakeLive && mapState.live.isEmpty()) {
                kotlinx.coroutines.withTimeoutOrNull(15_000) { androidx.compose.runtime.snapshotFlow { trip.stops }.first { it.isNotEmpty() } }
            }
            if (Api.dryRun && MapDebug.fakeLive && mapState.live.isEmpty()) trip.members.firstOrNull { it.userId != me && it.role != "GUEST" }?.let { m ->
                trip.stops.lastOrNull()?.let { s -> mapState.live = listOf(MapRemote.LiveFix(m.userId, m.name, m.hasAvatar, s.at, java.time.Instant.now().minusSeconds(420), null)) }
            }
            if (!ongoing && mapState.live.isEmpty()) break
            kotlinx.coroutines.delay(30_000)
        }
    }
    // Your own spot: tracking's last position when it is fresh, else asked once (only when location was given before).
    var ownFix by remember { androidx.compose.runtime.mutableStateOf<LonLat?>(null) }
    androidx.compose.runtime.LaunchedEffect(showLocate) { if (showLocate && Tracker.hasPermission(context)) currentLocation(context)?.let { ownFix = it } }
    val trackerFix = Tracker.lastFix?.takeIf { System.currentTimeMillis() - it.third < 30 * 60_000 }?.let { it.first to it.second }
    val selfAt = if (showLocate) trackerFix ?: ownFix else null
    androidx.compose.runtime.SideEffect { mapState.self = selfAt }
    var locating by remember { androidx.compose.runtime.mutableStateOf(false) }
    val locationRequest = rememberLocationRequest(
        stringResource(R.string.trip_loc_map_title),
        stringResource(R.string.trip_loc_map_body),
        onRefused = { msg, permanent -> mapNote = msg to permanent },
    )
    fun locate() {
        val camera = if (bigMap) cameraBig else cameraInline
        mapState.self?.let { camera?.flyTo(it, 13.0) }
        locationRequest.run(context) {
            locating = mapState.self == null
            scope.launch {
                val at = currentLocation(context)
                val wasKnown = mapState.self != null
                locating = false
                if (at != null) { ownFix = at; if (!wasKnown) (if (bigMap) cameraBig else cameraInline)?.flyTo(at, 13.0) }
                else if (!wasKnown) mapNote = Lang.text(R.string.trip_loc_not_found) to false
            }
        }
    }
    // The question on an ongoing trip you are not recording yet ("X is bezig. Route bijhouden?").
    var promptGone by remember { androidx.compose.runtime.mutableStateOf(false) }
    var promptReady by remember { androidx.compose.runtime.mutableStateOf(false) }
    androidx.compose.runtime.LaunchedEffect(Unit) { kotlinx.coroutines.delay(1200); promptReady = true }
    val promptAsked = remember(base.id) { base.remoteId?.let { TrackPromptPref.dismissed(context, it) } ?: true }
    val trackRequest = rememberLocationRequest(
        stringResource(R.string.track_loc_title),
        stringResource(R.string.trip_loc_route_body),
        notifications = true,
        onRefused = { msg, permanent -> mapNote = msg to permanent },
    )
    // Picking one day frames that day and its line; the whole trip again frames the whole trip.
    var dayPicked by remember { androidx.compose.runtime.mutableStateOf(false) }
    androidx.compose.runtime.LaunchedEffect(mapState.day) {
        if (!dayPicked) return@LaunchedEffect
        mapState.reloadRoutes()
        // Once that day's lines are in, both maps frame it the same way (TripMap.kt dayPoints): the one in the
        // page and the one full screen, so opening or closing the full map keeps the day in view.
        cameraInline?.reset()
        cameraBig?.reset()
    }
    // The photos on the map: whose the map settings say, and of the day on show.
    val mapPhotos = remember(media, mapState.photoUsers, mapState.day) {
        media.orEmpty().filter { (mapState.photoUsers?.contains(it.userId) ?: true) && (mapState.day == null || it.takenAt == mapState.day) }
    }
    // A photo tapped on the map: the timeline comes to it first, so the viewer grows out of its tile there and
    // closing flies back into the timeline, as the web's map brings the timeline to that photo.
    fun openFromMap(id: String) {
        scope.launch {
            if (tab != 0) { tab = 0; kotlinx.coroutines.delay(450) }
            // Where the tile is, also far below the screen (boundsInRoot is cut off at the screen's edge, so it would be empty).
            tiles.tiles[id]?.takeIf { it.isAttached }?.let { c ->
                val middle = c.localToRoot(androidx.compose.ui.geometry.Offset(0f, c.size.height / 2f)).y
                scroll.scrollBy(middle - with(density) { screenH.dp.toPx() } / 2f)
            }
            // A few frames for the rows near it to become real photos, so the viewer grows out of the right tile.
            repeat(3) { androidx.compose.runtime.withFrameNanos { } }
            viewing = id
        }
    }

    // Frame the trip: the middle of its stops, and a zoom that fits their spread.
    val points = trip.stops.map { it.at }.ifEmpty { trip.route }.ifEmpty { listOf(HomeAirport) }
    val lon = points.map { it.first }.average()
    val lat = points.map { it.second }.average()
    val spread = points.maxOf { p -> angle(p, lon to lat) }.coerceAtLeast(0.6)
    val zoom = (34.0 / spread).coerceIn(4.0, 70.0).toFloat()

    SlideHost(tripSettings, onClose = { tripSettings = null }, base = {
    Box(Modifier.fillMaxSize().background(cs.background)) {
        Column(Modifier.fillMaxSize().verticalScroll(scroll)) {
            Box(Modifier.fillMaxWidth().height(mapH)) {
                // The map (a heavy native view) starts once the page has slid in, so opening a trip stays smooth;
                // until then the page colour holds its place, and the map fades in over it.
                var mapReady by remember { androidx.compose.runtime.mutableStateOf(false) }
                androidx.compose.runtime.LaunchedEffect(Unit) { kotlinx.coroutines.delay(380); mapReady = true }
                if (mapReady) TripMap(
                    // Clear of the buttons at the top, and at the bottom of the day pill and the expand button
                    // (their top lies 88 dp up) with half a photo marker to spare.
                    trip, dark, Modifier.fillMaxSize(), fadeIn = true, bottomInsetDp = 64, topInsetDp = 100, photos = mapPhotos,
                    onPhoto = { m -> openFromMap(m.id) }, onGroup = { list, m -> mapViewing = list to m.id }, state = mapState, onCamera = { cameraInline = it },
                    onLongPress = if (canEdit && tab == 0) ({ at -> lineAt = at }) else null,
                    onSelf = if (canEdit) ({ pointsFor = trip.remoteId }) else null,
                )
                // Open the map full screen, from its own corner as on the web; the day, your own spot and a word when
                // the photos are off in the corners too. They fade away as the map scrolls under the top buttons.
                // The fading layer spans the whole map and the margins sit inside it: while it fades it is drawn on
                // its own, cut off at its edges, and with the margins outside it that cut the buttons' shadows off
                // straight along their left and bottom side (Mark).
                Box(Modifier.matchParentSize().graphicsLayer { alpha = (1f - scroll.value / (mapH.toPx() * 0.45f)).coerceIn(0f, 1f) }.padding(start = 14.dp, end = 14.dp, bottom = 44.dp)) {
                    MapCorners(
                        mapState, showLocate, locating, mapNote, onDays = { daySheet = true }, onLocate = { locate() },
                        onPhotosOff = { mapSheet = true }, onNote = { if (mapNote?.second == true) openAppSettings(context) },
                    ) {
                        RoundButton(onClick = { bigMap = true }, label = Lang.text(R.string.a11y_expand)) {
                            LineIcon(listOf(P("M4 9V4h5"), P("M20 9V4h-5"), P("M4 15v5h5"), P("M20 15v5h-5")), cs.onButton, size = 20.dp, stroke = 2.2f)
                        }
                    }
                }
                Box(
                    Modifier.fillMaxWidth().height(110.dp)
                        .background(Brush.verticalGradient(listOf(cs.background.copy(alpha = 0.55f), Color.Transparent))),
                )
            }

            // The sheet, pulled up over the bottom of the map.
            Column(
                Modifier.offset(y = (-30).dp).fillMaxWidth()
                    // Drawn round, not clipped: a clip makes this sheet one rounded layer, and touches far down a long
                    // timeline (some 8000 px into it) fell outside that layer's outline, so a tap on a photo did nothing.
                    .background(cs.background, RoundedCornerShape(topStart = 32.dp, topEnd = 32.dp))
                    .padding(horizontal = 16.dp),
            ) {
                Box(Modifier.align(Alignment.CenterHorizontally).padding(top = 10.dp).size(width = 36.dp, height = 4.dp).clip(CircleShape).background(cs.outlineVariant))
                CoverCard(trip, photos = media?.size, modifier = Modifier.padding(top = 14.dp), onPeople = if (trip.remoteId != null && !following) ({ people = true }) else null)
                Facts(
                    trip, Modifier.padding(top = 4.dp), photos = media?.size, stopsKnown = stopsKnown,
                    // The kilometres open how far that would have been in one straight line (Reach.kt).
                    // From the home page it is a page of its own, opened and closed the way a trip is.
                    onFact = { label ->
                        if (label == Lang.text(R.string.summary_fact_km) || label == Lang.text(R.string.trip_fact_km_home)) onReach?.invoke() ?: run { extra = "reach" }
                    },
                )
                // "X is bezig. Route bijhouden?" under the figures, above Tijdlijn and Routeplanner, until answered.
                TrackPrompt(
                    trip,
                    visible = promptReady && !promptGone && !promptAsked && trip.remoteId != null && ongoing && canTrack(trip) && !trackingHere && viewing == null && !bigMap,
                    onLater = { trip.remoteId?.let { TrackPromptPref.dismiss(context, it) }; promptGone = true },
                    onStart = {
                        val id = trip.remoteId
                        if (id != null) trackRequest.run(context) {
                            Tracker.start(context, id, trip.title, trip.start?.plusDays((trip.days - 1).toLong()))
                            haptics(Haptic.Confirm)
                            promptGone = true
                        }
                    },
                )

                // While the trip is under way and there are photos since your last visit: straight to the newest ones. It
                // opens in its place when they come in, as the question above does. The timeline itself keeps running
                // from the first day to the last, as the story it is.
                val newestDay = if (ongoing) newestDayToJump(media.orEmpty(), seenBefore) else null
                androidx.compose.animation.AnimatedVisibility(
                    newestDay != null,
                    enter = androidx.compose.animation.fadeIn(MaterialTheme.motionScheme.defaultEffectsSpec()) +
                        androidx.compose.animation.expandVertically(MaterialTheme.motionScheme.defaultSpatialSpec(), expandFrom = Alignment.Top),
                    exit = androidx.compose.animation.fadeOut(MaterialTheme.motionScheme.fastEffectsSpec()) +
                        androidx.compose.animation.shrinkVertically(MaterialTheme.motionScheme.fastSpatialSpec(), shrinkTowards = Alignment.Top),
                ) {
                    // As much room above it as the tabs under it have (Mark).
                    NewestPhotosButton(media.orEmpty(), Modifier.padding(top = 18.dp)) {
                        val day = newestDay ?: return@NewestPhotosButton
                        scope.launch {
                            if (tab != 0) {
                                // From the planner: the timeline first, and on once it stands.
                                tab = 0
                                kotlinx.coroutines.withTimeoutOrNull(1_500) { while (marks.topOf(day) == null) androidx.compose.runtime.withFrameNanos { } }
                            }
                            landOn { marks.topOf(day) }
                        }
                    }
                }

                Row(Modifier.fillMaxWidth().padding(top = 18.dp), horizontalArrangement = Arrangement.spacedBy(ButtonGroupDefaults.ConnectedSpaceBetween)) {
                    listOf(stringResource(R.string.trip_tab_timeline), stringResource(R.string.trip_tab_planner)).forEachIndexed { i, label ->
                        ToggleButton(
                            checked = tab == i,
                            onCheckedChange = { if (tab != i) haptics(Haptic.Tick); tab = i },
                            modifier = Modifier.weight(1f).height(48.dp),
                            shapes = if (i == 0) ButtonGroupDefaults.connectedLeadingButtonShapes() else ButtonGroupDefaults.connectedTrailingButtonShapes(),
                            colors = ToggleButtonDefaults.toggleButtonColors(
                                containerColor = cs.surfaceContainerHigh,
                                contentColor = cs.onSurfaceVariant,
                                checkedContainerColor = cs.primary,
                                checkedContentColor = cs.onPrimary,
                            ),
                        ) { Text(label, style = TextStyle(fontFamily = Outfit, fontWeight = FontWeight(600), fontSize = 15.sp)) }
                    }
                }

                // Over the timeline it would only say again what the strip at the top says, when the photos stand there.
                val saidAbove = tab == 0 && media != null && Data.live && !Offline.reachable
                (stopsError.takeIf { !following } ?: photosError)?.takeIf { !saidAbove }?.let { why ->
                    StopsRetryBar(why, Modifier.padding(top = 12.dp)) { stopsError = null; photosError = null; stopsTry++ }
                }

                // No animateContentSize here: it clips, which cut the places row off before the screen edge.
                Column(Modifier.padding(top = 16.dp)) {
                    // Tijdlijn and Routeplanner slide the way of the tab you picked, like Afgelopen reizen and Gedeeld.
                    val tabMotion = MaterialTheme.motionScheme
                    androidx.compose.animation.AnimatedContent(
                        tab,
                        transitionSpec = {
                            val dir = if (targetState > initialState) 1 else -1
                            // The fade is done below, not with fadeIn/fadeOut: those fade through an offscreen layer that
                            // cuts off everything outside the column, so the places row stopped short of the screen edge.
                            androidx.compose.animation.slideInHorizontally(tabMotion.defaultSpatialSpec()) { w -> dir * w / 5 } togetherWith
                                androidx.compose.animation.slideOutHorizontally(tabMotion.defaultSpatialSpec()) { w -> -dir * w / 5 } using
                                androidx.compose.animation.SizeTransform(clip = false)
                        },
                        label = "tripTab",
                    ) { which ->
                        val shown by transition.animateFloat(
                            transitionSpec = {
                                if (targetState == androidx.compose.animation.EnterExitState.Visible) tabMotion.defaultEffectsSpec() else tabMotion.fastEffectsSpec()
                            },
                            label = "tabFade",
                        ) { if (it == androidx.compose.animation.EnterExitState.Visible) 1f else 0f }
                        Column(Modifier.graphicsLayer { alpha = shown; compositingStrategy = androidx.compose.ui.graphics.CompositingStrategy.ModulateAlpha }) {
                            if (which == 0) Timeline(
                                trip, dark, media ?: emptyList<Media>().takeIf { photosError != null }, photosUnknown = media == null, looked = looked,
                                onPhoto = { m -> viewing = m.id }, bounds = tiles, hidden = openPhoto, onJump = { where -> scope.launch { landOn(where) } },
                                talk = talk, onComments = { m -> viewingComments = true; viewing = m.id }, marks = marks,
                            ) else if (following) FollowPlan(trip) else if (!stopsKnown) {
                                // The stops are not known yet, so no plan to start from scratch: wait, or the bar above says why not.
                                if (stopsError == null) Box(Modifier.fillMaxWidth().padding(vertical = 32.dp), contentAlignment = Alignment.Center) {
                                    androidx.compose.material3.CircularProgressIndicator(Modifier.size(28.dp), color = cs.primary, strokeWidth = 3.dp)
                                }
                            } else androidx.compose.runtime.key(plannerMemory) {
                                androidx.compose.runtime.CompositionLocalProvider(LocalTripPage provides host) { Planner(
                                    trip, dark, media = media,
                                    // A tapped stop: up to the map, which flies there.
                                    onFlyTo = { at -> scope.launch { scroll.animateScrollTo(0); cameraInline?.flyTo(at, 10.0) } },
                                    onPickOnMap = if (trip.remoteId != null) ({ picked -> pickFor = picked }) else null,
                                    memory = plannerMemory,
                                ) }
                            }
                        }
                    }
                }
                // With the navigation bar on "Altijd" it stays over this page: the end scrolls clear of it (AppCore.kt).
                Spacer(Modifier.height(if (AppPrefs.navBarAlways) 104.dp else 24.dp))
                Spacer(Modifier.windowInsetsBottomHeight(WindowInsets.navigationBars))
                // Room for the keyboard, so a field near the end can scroll above it.
                Spacer(Modifier.windowInsetsBottomHeight(WindowInsets.ime))
            }
        }

        // Back and the menu float over the map, in the corners where they belong.
        // The buttons wear the cover's tint, over the map with a soft shadow; once the bar stands at the top it takes
        // a wash of the cover and the buttons lose the shadow (Mark).
        val wash = androidx.compose.ui.graphics.lerp(cs.background, cs.primaryContainer, 0.55f)
        val topBg = cs.button
        val topInk = cs.onButton
        Column(Modifier.background(wash.copy(alpha = bar))) {
            Spacer(Modifier.windowInsetsTopHeight(WindowInsets.statusBars))
            Row(Modifier.fillMaxWidth().padding(horizontal = 12.dp, vertical = 6.dp), verticalAlignment = Alignment.CenterVertically) {
                RoundButton(onBack, label = Lang.text(R.string.a11y_back), bg = topBg, lift = 1f - bar) { LineIcon(listOf(P("M19 12H5"), P("m12 19-7-7 7-7")), topInk, size = 22.dp, stroke = 2.2f) }
                Text(
                    trip.title, maxLines = 1, overflow = androidx.compose.ui.text.style.TextOverflow.Ellipsis,
                    style = TextStyle(fontFamily = Outfit, fontWeight = FontWeight(600), fontSize = 19.sp, color = cs.onButton),
                    modifier = Modifier.weight(1f).padding(horizontal = 14.dp).graphicsLayer { alpha = bar; translationY = (1f - bar) * 12.dp.toPx() },
                )
                // Their own buttons, as on the web: people and sharing, the map's settings, the trip's settings.
                // One connected group, as Material 3 Expressive does it: round on the outside, tight where they meet.
                // The one whose panel is open turns into an orange pill, and back when the panel closes.
                data class TopButton(val open: Boolean, val go: () -> Unit, val icon: List<Shape24>, val size: androidx.compose.ui.unit.Dp, val stroke: Float, val label: String, val menu: (@Composable () -> Unit)? = null)
                val buttons = buildList {
                    if (trip.remoteId != null && !following) add(TopButton(people, { people = true }, Glyphs.friends, 22.dp, 1.9f, Lang.text(R.string.a11y_people)))
                    add(TopButton(mapSheet, { mapSheet = true }, listOf(P("M9 4 3 6.5v13.5l6-2.5 6 2.5 6-2.5V4l-6 2.5Z"), P("M9 4v13.5"), P("M15 6.5V20")), 21.dp, 1.9f, Lang.text(R.string.a11y_map)))
                    // A followed trip has no settings: its place offers sharing the link and stopping.
                    if (following) add(TopButton(followMenu, { followMenu = true }, Glyphs.dotsCircles, 22.dp, 1.8f, Lang.text(R.string.a11y_more), menu = {
                        FollowTripMenu(base.id, followMenu, onDismiss = { followMenu = false }, onStopped = onBack)
                    }))
                    else if (trip.remoteId != null) add(TopButton(tripSettings == true, { tripSettings = true }, Glyphs.settings, 21.dp, 1.8f, Lang.text(R.string.a11y_trip_settings)))
                }
                // One shadow for the group as one shape: a shadow per button fell over its neighbour (Mark).
                Row(Modifier.mapLift(RoundedCornerShape(24.dp), cs.background.luminance() < 0.5f, lift = 1f - bar), horizontalArrangement = Arrangement.spacedBy(3.dp), verticalAlignment = Alignment.CenterVertically) {
                    buttons.forEachIndexed { i, b ->
                        val spatial = MaterialTheme.motionScheme.defaultSpatialSpec<androidx.compose.ui.unit.Dp>()
                        val outer = 24.dp; val inner = 8.dp
                        val tl by androidx.compose.animation.core.animateDpAsState(if (b.open || i == 0) outer else inner, spatial, label = "tl")
                        val tr by androidx.compose.animation.core.animateDpAsState(if (b.open || i == buttons.lastIndex) outer else inner, spatial, label = "tr")
                        val w by androidx.compose.animation.core.animateDpAsState(if (b.open) 64.dp else 54.dp, spatial, label = "w")
                        val bg by androidx.compose.animation.animateColorAsState(if (b.open) cs.primary else topBg, MaterialTheme.motionScheme.defaultEffectsSpec(), label = "bg")
                        val fg by androidx.compose.animation.animateColorAsState(if (b.open) cs.onPrimary else topInk, MaterialTheme.motionScheme.defaultEffectsSpec(), label = "fg")
                        val shape = RoundedCornerShape(topStart = tl, bottomStart = tl, topEnd = tr, bottomEnd = tr)
                        Box(Modifier.size(width = w, height = 48.dp).clip(shape).background(bg).press(b.go).a11y(b.label), contentAlignment = Alignment.Center) {
                            LineIcon(b.icon, fg, size = b.size, stroke = b.stroke)
                            b.menu?.invoke()
                        }
                    }
                }
            }
        }
        // The route planner's undo pill, over the whole page: low on the screen, or just above the keyboard while it is
        // up (Planner.kt). Clear of the navigation bar when that stays over the page ("Altijd").
        val float = host.float
        val lastFloat = remember { androidx.compose.runtime.mutableStateOf<(@Composable () -> Unit)?>(null) }
        if (float != null) lastFloat.value = float
        // It rides on the keyboard frame by frame: as the keyboard comes up it lifts the pill once it reaches it, and
        // going down it lets the pill back down to its own place, with no step in between (Mark).
        val imeInsets = WindowInsets.ime
        val navInsets = WindowInsets.navigationBars
        val rest = if (AppPrefs.navBarAlways) 96.dp else 16.dp
        androidx.compose.animation.AnimatedVisibility(
            float != null,
            modifier = Modifier.align(Alignment.BottomCenter).padding(horizontal = 16.dp)
                .offset { androidx.compose.ui.unit.IntOffset(0, -maxOf(navInsets.getBottom(this) + rest.roundToPx(), imeInsets.getBottom(this) + 12.dp.roundToPx())) },
            enter = androidx.compose.animation.fadeIn(MaterialTheme.motionScheme.defaultEffectsSpec()) + androidx.compose.animation.slideInVertically(MaterialTheme.motionScheme.defaultSpatialSpec()) { it / 2 },
            exit = androidx.compose.animation.fadeOut(MaterialTheme.motionScheme.fastEffectsSpec()) + androidx.compose.animation.slideOutVertically(MaterialTheme.motionScheme.fastSpatialSpec()) { it / 2 },
        ) { lastFloat.value?.invoke() }
        // Back to the top once the map has scrolled away, as on the web; arriving there shows the whole trip again.
        // It steps aside while typing and at the very end, where it would sit on the search results and their buttons.
        @OptIn(androidx.compose.foundation.layout.ExperimentalLayoutApi::class)
        val typing = WindowInsets.isImeVisible
        val atEnd = scroll.maxValue - scroll.value < with(density) { 140.dp.toPx() }
        androidx.compose.animation.AnimatedVisibility(
            scroll.value > with(density) { (mapH + 80.dp).toPx() } && viewing == null && !typing && !atEnd && tab == 0,
            modifier = Modifier.align(Alignment.BottomEnd).padding(end = 18.dp, bottom = 24.dp).windowInsetsPadding(WindowInsets.navigationBars),
            enter = androidx.compose.animation.fadeIn(MaterialTheme.motionScheme.defaultEffectsSpec()) + androidx.compose.animation.scaleIn(MaterialTheme.motionScheme.fastSpatialSpec(), initialScale = 0.6f),
            exit = androidx.compose.animation.fadeOut(MaterialTheme.motionScheme.fastEffectsSpec()) + androidx.compose.animation.scaleOut(MaterialTheme.motionScheme.fastSpatialSpec(), targetScale = 0.6f),
        ) {
            Box(Modifier.size(52.dp).clip(CircleShape).background(cs.primaryContainer).press { scope.launch { scroll.animateScrollTo(0) } }, contentAlignment = Alignment.Center) {
                LineIcon(listOf(P("M12 19V5"), P("m5 12 7-7 7 7")), cs.onPrimaryContainer, size = 22.dp, stroke = 2.2f)
            }
        }
        // A grip on the right edge to throw the timeline down with, and the day you are passing beside it.
        FastScroll(
            scroll, marks, enabled = tab == 0 && collapsed && viewing == null && !bigMap,
            topInset = with(density) { WindowInsets.statusBars.getTop(this).toDp() } + 72.dp,
            bottomInset = with(density) { WindowInsets.navigationBars.getBottom(this).toDp() } + 96.dp,
        )
        // The map full screen: it grows open and closes with back or the cross.
        androidx.compose.animation.AnimatedVisibility(
            bigMap,
            enter = androidx.compose.animation.fadeIn(MaterialTheme.motionScheme.defaultEffectsSpec()) + androidx.compose.animation.scaleIn(MaterialTheme.motionScheme.defaultSpatialSpec(), initialScale = 0.92f),
            exit = androidx.compose.animation.fadeOut(MaterialTheme.motionScheme.fastEffectsSpec()) + androidx.compose.animation.scaleOut(MaterialTheme.motionScheme.fastSpatialSpec(), targetScale = 0.92f),
        ) {
            // Predictive back: the full map shrinks with the finger and the trip page shows behind it.
            var backT by remember { androidx.compose.runtime.mutableFloatStateOf(0f) }
            androidx.activity.compose.PredictiveBackHandler { events ->
                try { events.collect { backT = it.progress }; bigMap = false } catch (e: kotlin.coroutines.cancellation.CancellationException) { backT = 0f; throw e }
            }
            // Behind it the map's own empty colour (TripMap.kt), so it fades in from the map, not from the page.
            Box(Modifier.fillMaxSize().graphicsLayer { val k = 1f - 0.12f * backT; scaleX = k; scaleY = k; shape = RoundedCornerShape((32 * backT).dp.toPx()); clip = true }.background(if (dark) Color(0xFF14181D) else Color(0xFFF3ECE2))) {
                // Clear of the clock and the cross at the top and of the gesture bar at the bottom.
                val topDp = with(density) { WindowInsets.statusBars.getTop(this).toDp().value.toInt() } + 72
                val bottomDp = with(density) { WindowInsets.navigationBars.getBottom(this).toDp().value.toInt() }
                TripMap(
                    // Clear of the day pill and the buttons at the bottom too.
                    trip, dark, Modifier.fillMaxSize(), bottomInsetDp = bottomDp + 60, topInsetDp = topDp, fadeIn = true, photos = mapPhotos,
                    onPhoto = { m -> bigMap = false; openFromMap(m.id) }, onGroup = { list, m -> mapViewing = list to m.id }, state = mapState, onCamera = { cameraBig = it },
                    onLongPress = if (canEdit) ({ at -> lineAt = at }) else null,
                    onSelf = if (canEdit) ({ pointsFor = trip.remoteId }) else null,
                )
                Box(Modifier.fillMaxSize().windowInsetsPadding(WindowInsets.navigationBars).padding(start = 14.dp, end = 14.dp, bottom = 16.dp)) {
                    MapCorners(
                        mapState, showLocate, locating, mapNote, onDays = { daySheet = true }, onLocate = { locate() },
                        onPhotosOff = { mapSheet = true }, onNote = { if (mapNote?.second == true) openAppSettings(context) },
                    ) {}
                }
                Column {
                    Spacer(Modifier.windowInsetsTopHeight(WindowInsets.statusBars))
                    Box(Modifier.padding(12.dp)) {
                        RoundButton(onClick = { bigMap = false }, label = Lang.text(R.string.common_close)) { LineIcon(listOf(P("M18 6 6 18"), P("m6 6 12 12")), cs.onButton, size = 22.dp, stroke = 2.2f) }
                    }
                }
            }
        }
        // The photo choice from before "Allemaal aan" or "uit", so a second tap on it goes back to that.
        var photosBefore by remember { androidx.compose.runtime.mutableStateOf<Set<String>?>(null) }
        if (mapSheet) MapSheet(onDismiss = { mapSheet = false }, layers = trip.remoteId?.let { id ->
            // Only travellers who put something on this map: a switch for someone with nothing on it does nothing.
            val contributed = mapState.routes.orEmpty().filter { it.points.isNotEmpty() }.map { it.userId }.toSet() + media.orEmpty().map { it.userId } + mapState.live.map { it.userId }
            val members = trip.members.filter { it.userId in contributed }.ifEmpty { trip.members.filter { it.role != "GUEST" } }
            val primary = primaryTraveller(trip, mapState.routes)
            val photoSet = mapState.photoUsers ?: trip.members.map { it.userId }.toSet()
            fun savePhotos(set: Set<String>?) { mapState.photoUsers = set; MapPhotosPref.set(id, set) }
            MapLayers(
                members, mapState.routeUsers ?: emptySet(), photoSet, mapState.live,
                colorOf = { routeColor(trip, it, primary, dark) },
                onRoute = { uid -> val cur = mapState.routeUsers ?: emptySet(); mapState.routeUsers = if (uid in cur) cur - uid else cur + uid },
                onPhoto = { uid -> photosBefore = null; savePhotos(if (uid in photoSet) photoSet - uid else photoSet + uid) },
                onAllPhotos = { on, press ->
                    if (press) { if (photosBefore == null) photosBefore = photoSet; savePhotos(if (on) null else emptySet()) }
                    else photosBefore?.let { savePhotos(it); photosBefore = null }
                },
            )
        })
        val locked = following && viewing == null && mapViewing == null && !bigMap && FollowStore.locked(base.id)
        androidx.compose.runtime.LaunchedEffect(locked) { if (locked) askPassword = true }
        if (askPassword) FollowIds.parse(base.id)?.first?.let { key ->
            FollowPasswordSheet(key, onDismiss = { askPassword = false }, onOpened = { stopsTry++ })
        }
        if (daySheet) DaySheet(mapState, onPick = { d -> dayPicked = true; mapState.day = d }, onDismiss = { daySheet = false },
            placeOf = { d -> trip.stops.lastOrNull { s -> s.start != null && !s.start.isAfter(d) }?.name }, tripStart = trip.start)
        lineAt?.let { at ->
            LineMenuSheet(
                trip, mapState, at, onDismiss = { lineAt = null }, onTrain = { prefill -> trainFor = at to prefill },
                run = { block, done ->
                    scope.launch { mapNote = runCatching { block(); mapState.reloadRoutes() }.fold({ done to false }, { (it.message ?: Lang.text(R.string.common_failed)) to false }) }
                },
            )
        }
        trainFor?.let { (at, prefill) ->
            TrainSheet(prefill, onDraw = { from, to ->
                trip.remoteId?.let { id -> MapRemote.drawTrain(id, at, from, to); mapState.reloadRoutes(); mapNote = Lang.text(R.string.trip_train_drawn) to false }
            }, onDismiss = { trainFor = null })
        }
        pointsFor?.let { id -> PointsEditor(id, onClose = { pointsFor = null; scope.launch { mapState.reloadRoutes() } }) }
        pickFor?.let { picked -> MapPickDialog(trip, dark, onPicked = { picked(it) }, onDismiss = { pickFor = null }) }
        if (people) PeopleSheet(
            trip, onDismiss = { people = false }, onChanged = { scope.launch { Data.load() } },
            // The sheet stays open under the book or the summary, so back comes back to it as it was.
            onMake = if (!trip.upcoming && media?.isNotEmpty() == true) ({ which -> fromPeople = which }) else null,
        )
        fromPeople?.let { which -> if (people) ExtraOverSheet(trip, dark, which, onClose = { fromPeople = null }) else fromPeople = null }
        // While paging in the viewer the timeline brings that photo to the middle, so closing flies back into it.
        // Not for the photo just tapped: that tile is on screen already, and the page must not move under the opening photo.
        var paged by remember { androidx.compose.runtime.mutableStateOf(false) }
        androidx.compose.runtime.LaunchedEffect(viewing) { paged = false }
        androidx.compose.runtime.LaunchedEffect(openPhoto) {
            val id = openPhoto ?: return@LaunchedEffect
            if (id != viewing) paged = true
            if (!paged) return@LaunchedEffect
            val r = tiles.rect(id) ?: return@LaunchedEffect
            val screen = with(density) { screenH.dp.toPx() }
            if (r.top < screen * 0.15f || r.bottom > screen * 0.85f) scroll.animateScrollBy(r.center.y - screen / 2f)
        }
        // The photo on show was taken off the trip meanwhile: the viewer is gone, so nothing may count as open any more.
        androidx.compose.runtime.LaunchedEffect(media, viewing) {
            val now = media
            if (viewing != null && now != null && now.none { it.id == viewing }) { viewing = null; openPhoto = null }
        }
        // A tapped photo opens full screen over everything, the toolbar included.
        viewing?.let { id ->
            val photos = media.orEmpty()
            if (photos.any { it.id == id }) PhotoViewer(trip, photos, id, bounds = tiles, onCurrent = { openPhoto = it }, startComments = viewingComments, onClose = { viewing = null })
        }
        mapViewing?.let { (list, id) ->
            androidx.compose.runtime.key(id) { PhotoViewer(trip, list, id, strip = true, onClose = { mapViewing = null }) }
        }

        TripExtras(trip, dark, extra, onClose = { extra = null })
    }
    }) {
        TripSettingsPage(
            trip, onBack = { tripSettings = null }, onChanged = { scope.launch { Data.load() } },
            onPeople = { people = true }, onGone = { tripSettings = null; onBack() },
        )
    }
}

@Composable
private fun RoundButton(onClick: () -> Unit = {}, label: String? = null, bg: Color? = null, lift: Float = 1f, content: @Composable () -> Unit) {
    val cs = MaterialTheme.colorScheme
    // The lively pair (on a trip's page the cover's tint) with a soft warm shadow over the map; [lift] drops the
    // shadow in the bar at the top.
    Box(
        Modifier.size(48.dp).mapLift(CircleShape, cs.background.luminance() < 0.5f, lift).clip(CircleShape).background(bg ?: cs.button).press(onClick).then(if (label != null) Modifier.a11y(label) else Modifier),
        contentAlignment = Alignment.Center,
    ) { content() }
}

@Composable
private fun People(people: List<Person>, extra: Int, ring: Color = MaterialTheme.colorScheme.background) {
    val cs = MaterialTheme.colorScheme
    // Two faces then "+n", as on the cards; three people show all three.
    val faces = people.take(if (people.size + extra <= 3) 3 else 2)
    val more = people.size - faces.size + extra
    val count = faces.size + if (more > 0) 1 else 0
    if (count == 0) return
    Box(Modifier.width(36.dp + 24.dp * (count - 1)).height(36.dp)) {
        faces.forEachIndexed { i, p ->
            Box(Modifier.offset(x = 24.dp * i).size(36.dp).background(ring, CircleShape).padding(2.dp)) {
                Avatar(p.userId, p.name, p.hasAvatar, p.color, Modifier.matchParentSize())
            }
        }
        if (more > 0) {
            Box(Modifier.offset(x = 24.dp * faces.size).size(36.dp).background(ring, CircleShape).padding(2.dp).background(cs.secondaryContainer, CircleShape), contentAlignment = Alignment.Center) {
                Text("+$more", style = TextStyle(fontFamily = Outfit, fontWeight = FontWeight(700), fontSize = 12.sp, color = cs.onSecondaryContainer))
            }
        }
    }
}

/**
 * The figures of a trip, as (value, label). As the web (lib/tripFacts.ts): the first four that have something to
 * say, the trip's own choice (Reisinstellingen > Feitjes) first, topped up from a fixed order: distance, days,
 * stops (only for a route of two or more), photos, travellers (more than you alone), countries. Before it starts,
 * how long until it does comes first, and distance and photos wait for the trip itself. A trip under way counts
 * as one that has started: its kilometres and photos are what is new on it.
 */
private fun factsOf(trip: Trip, photos: Int?, stopsKnown: Boolean): List<Pair<String?, String>> {
    val beforeStart = trip.startsInDays != null
    // While the stops and photos are still on their way, their tiles already stand with their label and only
    // the number waits (null), guessed from what the trip list knows, so the labels never pop in afterwards.
    val travellers = trip.members.count { it.role != "GUEST" && !it.pending }.takeIf { it > 0 } ?: (trip.people.size + trip.extraPeople)
    val stops = TripFigures.stopPlaceCount(trip.stops)
    val countries = TripFigures.countryCount(trip.stops)
    val photosWaiting = trip.remoteId != null && photos == null
    // Each figure that has something to say, by its id.
    val facts = linkedMapOf<String, Pair<String?, String>>()
    // A city trip says how far it is from home rather than the few kilometres walked there (CityTrip).
    val city = CityTrip.of(trip)
    if (!beforeStart && city != null) facts["km"] = "%,d".format(Lang.locale, city.km) to Lang.text(R.string.trip_fact_km_home)
    else if (!beforeStart) trip.km?.takeIf { it > 0 }?.let { facts["km"] = "%,d".format(Lang.locale, it) to Lang.text(R.string.summary_fact_km) }
    trip.days.takeIf { it > 0 }?.let { facts["days"] = "$it" to (if (it == 1) Lang.text(R.string.home_day) else Lang.text(R.string.home_days)) }
    // While the page's own stops and photos are on their way, the numbers the trip list already has stand in, so
    // the tiles are filled from the first frame (only a number the list does not know waits).
    // Best of all the figures this page itself counted last time.
    // A guess of one stop or none means no tile at all: as a waiting label it stood there without a number for good on
    // an empty trip.
    if (!stopsKnown) (FactsMemory.stops(trip.id) ?: trip.stopPoints.size).takeIf { it > 1 }?.let { facts["stops"] = "$it" to "stops" } else stops.takeIf { it > 1 }?.let { facts["stops"] = "$it" to "stops" }
    if (!beforeStart) {
        val photoGuess = FactsMemory.photos(trip.id) ?: trip.photos
        // A trip the list says has no photos gets no waiting tile: it stood empty and then went again (Mark).
        if (photosWaiting) { if (photoGuess > 0) facts["photos"] = "$photoGuess" to (if (photoGuess == 1) Lang.text(R.string.trip_fact_photo) else Lang.text(R.string.summary_fact_photos)) }
        else (photos ?: trip.photos).takeIf { it > 0 }?.let { facts["photos"] = "$it" to (if (it == 1) Lang.text(R.string.trip_fact_photo) else Lang.text(R.string.summary_fact_photos)) }
    }
    travellers.takeIf { it > 1 }?.let { facts["travellers"] = "$it" to Lang.text(R.string.trip_fact_travellers) }
    // Before the stops are in, the trip list's countries stand in, so the tile is there from the first frame even on
    // a trip opened for the first time (Mark); the stops' own count follows and rolls if it differs.
    (if (stopsKnown) countries else TripFigures.countryCountOfCodes(trip.countryCodes)).takeIf { it > 0 }?.let { facts["countries"] = "$it" to (if (it == 1) Lang.text(R.string.trip_fact_country) else Lang.text(R.string.summary_fact_countries)) }
    val chosen = TripFactsPref.chosen[trip.id] ?: trip.remoteId?.let { TripFactsPref.chosen[it] }
    if (!beforeStart) return TripFigures.pickFacts(facts, chosen)
    val toGo = "${trip.startsInDays}" to (if (trip.startsInDays == 1) Lang.text(R.string.trip_day_to_go) else Lang.text(R.string.trip_days_to_go))
    return listOf(toGo) + TripFigures.pickFacts(facts, chosen, TripFigures.MaxFacts - 1)
}

/**
 * The trip's cover at the top of the sheet, as on the web: the photo, the name
 * in Fraunces, the dates, and the figures as pills on the photo. Without a
 * photo the card is the trip's colour with the compass, like the next trip.
 */
@Composable
private fun CoverCard(trip: Trip, photos: Int?, modifier: Modifier = Modifier, onPeople: (() -> Unit)? = null) {
    val hasPhoto = trip.coverId != null || trip.cover != null
    Box(modifier.fillMaxWidth().height(236.dp).clip(RoundedCornerShape(topStart = 32.dp, topEnd = 32.dp, bottomStart = 6.dp, bottomEnd = 6.dp))) {
        if (hasPhoto) {
            Cover(trip, Modifier.fillMaxSize(), size = "preview")
            Box(Modifier.fillMaxSize().background(Brush.verticalGradient(0.35f to Color.Transparent, 1f to Color.Black.copy(alpha = 0.62f))))
        } else {
            val deep = Color(0xFF1B2440).copy(alpha = 0.55f).compositeOver(trip.color)
            Box(Modifier.fillMaxSize().background(Brush.linearGradient(listOf(trip.color, deep))))
            LineIcon(
                Glyphs.compass, Color.White, size = 190.dp, stroke = 1.3f,
                modifier = Modifier.align(Alignment.TopEnd).offset(x = 50.dp, y = (-26).dp).graphicsLayer { rotationZ = -12f; alpha = 0.16f },
            )
        }
        // The faces open people and sharing, as on the web.
        Box(Modifier.align(Alignment.TopEnd).padding(14.dp).clip(CircleShape).clickable(enabled = onPeople != null) { onPeople?.invoke() }) {
            People(trip.people, trip.extraPeople, ring = Color.White.copy(alpha = 0.9f))
        }
        Column(Modifier.align(Alignment.BottomStart).fillMaxWidth().padding(20.dp)) {
            Text(
                trip.title, maxLines = 2, overflow = androidx.compose.ui.text.style.TextOverflow.Ellipsis,
                style = TextStyle(fontFamily = Outfit, fontWeight = FontWeight(700), fontSize = 32.sp, lineHeight = 35.sp, letterSpacing = (-0.02).em, color = Color.White,
                    shadow = androidx.compose.ui.graphics.Shadow(Color.Black.copy(alpha = 0.3f), blurRadius = 10f)),
            )
            Text(trip.dates, style = TextStyle(fontFamily = Inter, fontWeight = FontWeight(500), fontSize = 15.sp, color = Color.White.copy(alpha = 0.88f)), modifier = Modifier.padding(top = 2.dp))
        }
    }
}

/** Days, distance, stops and photos as one connected slab. */
@Composable
private fun Facts(
    trip: Trip, modifier: Modifier = Modifier, photos: Int? = null, stopsKnown: Boolean = true,
    /** A tap on a figure, by its label. */
    onFact: ((label: String) -> Unit)? = null,
) {
    val fresh = chosenFacts(trip, photos, stopsKnown) ?: factsOf(trip, photos, stopsKnown)
    // Until the page's own stops and photos are in, the row this trip showed last time stands, so it opens with all
    // its figures at once and never gets a fourth a moment later (Mark).
    val loading = !stopsKnown || (trip.remoteId != null && photos == null)
    val items = if (loading) FactsMemory.row(trip.id)?.takeIf { it.size >= fresh.size } ?: fresh else fresh
    androidx.compose.runtime.LaunchedEffect(trip.id, loading, fresh) { if (!loading) FactsMemory.keepRow(trip.id, fresh) }
    // What this page counted, kept for the next time it opens, so its figures stand right from the first frame.
    androidx.compose.runtime.LaunchedEffect(trip.id, stopsKnown, trip.stops, photos) {
        if (stopsKnown && trip.remoteId != null) FactsMemory.keep(trip.id, stops = TripFigures.stopPlaceCount(trip.stops))
        if (photos != null) FactsMemory.keep(trip.id, photos = photos)
    }
    val opened = remember { android.os.SystemClock.uptimeMillis() }
    // Whatever the page finds out while it opens (its own count of photos and stops coming in, the phone's own
    // photos joining) simply takes its place, no roll: Mark wants the figures to stand there. Only a change that
    // comes once the page has been open a while rolls, so you see it change.
    // The tone of the cover above, so the figures belong to it and stand off the page.
    val cs = MaterialTheme.colorScheme
    val dark = cs.background.luminance() < 0.5f
    val tone = coverTone(trip)
    // Lively, not darker (Mark): a light, saturated tint of the cover's colour with a deep ink of the same
    // colour, instead of a greyer beige under dark text.
    val (vTile, vInk) = Vibe.pair(Vibe.toneOf(tone, trip.color), dark)
    val tile by androidx.compose.animation.animateColorAsState(vTile, MaterialTheme.motionScheme.slowEffectsSpec(), label = "factsTone")
    val ink by androidx.compose.animation.animateColorAsState(vInk, MaterialTheme.motionScheme.slowEffectsSpec(), label = "factsInk")
    // The row only fades over as a whole when its tiles change (another set of labels); a number that comes in
    // fades into its own tile below, so the labels stand still while the page loads.
    val labels = items.map { it.second }
    androidx.compose.animation.Crossfade(labels, animationSpec = MaterialTheme.motionScheme.defaultEffectsSpec(), label = "facts") { shownLabels ->
    Row(modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(4.dp)) {
        shownLabels.forEachIndexed { i, label ->
            val value = items.getOrNull(i)?.takeIf { it.second == label }?.first
            val lastIndex = shownLabels.lastIndex
            // Joined to the cover above it: tight on top, round only at the outer bottom corners.
            val shape = RoundedCornerShape(
                topStart = 6.dp, topEnd = 6.dp,
                bottomStart = if (i == 0) 24.dp else 6.dp, bottomEnd = if (i == lastIndex) 24.dp else 6.dp,
            )
            Column(
                // A longer label gets a wider tile, so it reads whole: days to go, or how far from home.
                Modifier.weight(if (i == 0 && trip.startsInDays != null) 1.5f else if (label == Lang.text(R.string.trip_fact_km_home)) 1.3f else 1f)
                    .clip(shape).background(tile)
                    .then(if (onFact != null && value != null) Modifier.dip { onFact(label) } else Modifier)
                    .padding(horizontal = 12.dp, vertical = 12.dp),
            ) {
                // A value not known yet is simply empty space of the number's exact height (no grey block for a
                // split second), so the tile keeps its size; the number is there the moment it is known.
                val style = TextStyle(fontFamily = Outfit, fontWeight = FontWeight(700), fontSize = 21.sp, letterSpacing = (-0.02).em, color = ink)
                // The first value simply stands there. One that turns out different once the page has checked it
                // rolls up or down to the new value (Mark), after the page has settled so you see it change.
                var shown by remember(label) { androidx.compose.runtime.mutableStateOf<String?>(value) }
                var roll by remember(label) { androidx.compose.runtime.mutableStateOf(false) }
                androidx.compose.runtime.LaunchedEffect(value) {
                    if (value == null || shown == null) { if (value != null) { roll = false; shown = value }; return@LaunchedEffect }
                    if (value != shown) {
                        roll = true
                        val wait = 900L - (android.os.SystemClock.uptimeMillis() - opened)
                        if (wait > 0) kotlinx.coroutines.delay(wait)
                        shown = value
                    }
                }
                androidx.compose.animation.AnimatedContent(
                    shown,
                    transitionSpec = {
                        if (initialState == null || !roll) androidx.compose.animation.EnterTransition.None togetherWith androidx.compose.animation.ExitTransition.None
                        else {
                            val up = (targetState?.replace(".", "")?.replace(",", "")?.toIntOrNull() ?: 0) > (initialState?.replace(".", "")?.replace(",", "")?.toIntOrNull() ?: 0)
                            val spec = androidx.compose.animation.core.tween<androidx.compose.ui.unit.IntOffset>(420, easing = androidx.compose.animation.core.CubicBezierEasing(0.2f, 0f, 0f, 1f))
                            (androidx.compose.animation.slideInVertically(spec) { if (up) it else -it } + androidx.compose.animation.fadeIn(androidx.compose.animation.core.tween(300))) togetherWith
                                (androidx.compose.animation.slideOutVertically(spec) { if (up) -it else it } + androidx.compose.animation.fadeOut(androidx.compose.animation.core.tween(200)))
                        }.using(androidx.compose.animation.SizeTransform(clip = true))
                    },
                    label = "fact",
                ) { v -> Text(v ?: "0", maxLines = 1, style = if (v != null) style else style.copy(color = Color.Transparent)) }
                Text(label, maxLines = 1, style = TextStyle(fontFamily = Inter, fontWeight = FontWeight(500), fontSize = 12.sp, color = ink.copy(alpha = 0.78f)))
            }
        }
    }
    }
}

/** The photos of the trip in a mosaic, one wide tile then rows of three. */
@Composable
private fun PhotoGrid(trip: Trip) {
    val scenes = Scene.entries
    Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
        Box(Modifier.fillMaxWidth().height(190.dp).clip(RoundedCornerShape(topStart = 26.dp, topEnd = 26.dp, bottomStart = 6.dp, bottomEnd = 6.dp))) {
            Scenery(trip.cover ?: Scene.Mountains, Modifier.fillMaxSize())
        }
        for (row in 0 until 3) {
            Row(horizontalArrangement = Arrangement.spacedBy(4.dp)) {
                for (k in 0 until 3) {
                    val last = row == 2
                    val shape = RoundedCornerShape(
                        topStart = 6.dp, topEnd = 6.dp,
                        bottomStart = if (last && k == 0) 26.dp else 6.dp, bottomEnd = if (last && k == 2) 26.dp else 6.dp,
                    )
                    Box(Modifier.weight(1f).height(110.dp).clip(shape)) { Scenery(scenes[(row * 3 + k + 2) % scenes.size], Modifier.fillMaxSize()) }
                }
            }
        }
    }
}

/**
 * The figures a trip's page counted the last time it was open (stops, photos), kept on the phone so the page
 * opens with them at once instead of a guess from the trip list that changes a moment later.
 */
object FactsMemory {
    private var prefs: android.content.SharedPreferences? = null
    private val cache = HashMap<String, Int>()
    fun init(context: android.content.Context) { prefs = context.getSharedPreferences("mms.next.facts", android.content.Context.MODE_PRIVATE) }
    private fun get(key: String): Int? = cache[key] ?: prefs?.getInt(key, -1)?.takeIf { it >= 0 }?.also { cache[key] = it }
    // "places", not "stops": the stops figure now counts day trips too (TripFigures.stopPlaceCount), so a count
    // kept before that is not shown for a moment and then corrected.
    fun stops(id: String): Int? = get("$id.places")
    fun photos(id: String): Int? = get("$id.photos")
    private val rows = HashMap<String, String>()
    /** The figures (value, label) this trip showed last time, in the language the app speaks now. */
    fun row(id: String): List<Pair<String?, String>>? {
        val raw = rows[id] ?: prefs?.getString("$id.row", null)?.also { rows[id] = it } ?: return null
        if (raw.substringBefore('\u001D') != Lang.current) return null
        val body = raw.substringAfter('\u001D').takeIf { it.isNotEmpty() } ?: return null
        return body.split('\u001E').map { e -> e.substringBefore('\u001F').ifEmpty { null } to e.substringAfter('\u001F') }
    }
    fun keepRow(id: String, row: List<Pair<String?, String>>) {
        if (row.isEmpty()) return
        val raw = Lang.current + '\u001D' + row.joinToString("\u001E") { (v, l) -> (v ?: "") + '\u001F' + l }
        if (rows[id] == raw) return
        rows[id] = raw
        prefs?.edit()?.putString("$id.row", raw)?.apply()
    }
    fun keep(id: String, stops: Int? = null, photos: Int? = null) {
        val e = prefs?.edit() ?: return
        stops?.let { if (cache["$id.places"] != it) { cache["$id.places"] = it; e.putInt("$id.places", it) } }
        photos?.let { if (cache["$id.photos"] != it) { cache["$id.photos"] = it; e.putInt("$id.photos", it) } }
        e.apply()
    }
}
