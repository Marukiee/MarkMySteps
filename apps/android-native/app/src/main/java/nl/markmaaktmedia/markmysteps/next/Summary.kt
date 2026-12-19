package nl.markmaaktmedia.markmysteps.next

import androidx.compose.ui.res.pluralStringResource

import androidx.compose.ui.res.stringResource

import androidx.compose.foundation.layout.requiredSize

import android.content.ContentValues
import android.content.Context
import android.content.Intent
import android.graphics.Bitmap
import android.net.Uri
import android.provider.MediaStore
import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.AnimatedVisibilityScope
import androidx.compose.animation.ExperimentalSharedTransitionApi
import androidx.compose.animation.SharedTransitionLayout
import androidx.compose.animation.SharedTransitionScope
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.scaleIn
import androidx.compose.animation.slideInHorizontally
import androidx.compose.animation.slideOutHorizontally
import androidx.compose.animation.togetherWith
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.interaction.collectIsPressedAsState
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.navigationBars
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBars
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.layout.windowInsetsBottomHeight
import androidx.compose.foundation.layout.windowInsetsTopHeight
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.ButtonGroupDefaults
import androidx.compose.material3.MaterialShapes
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.foundation.text.TextAutoSize
import androidx.compose.material3.ToggleButton
import androidx.compose.material3.ToggleButtonDefaults
import androidx.compose.material3.ripple
import androidx.compose.material3.toShape
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.compositionLocalOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.composed
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawWithContent
import androidx.compose.ui.draw.shadow
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.asAndroidBitmap
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.layer.drawLayer
import androidx.compose.ui.graphics.drawscope.scale
import androidx.compose.ui.graphics.rememberGraphicsLayer
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.layout.onGloballyPositioned
import androidx.compose.ui.layout.positionInRoot
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.IntSize
import androidx.compose.ui.unit.TextUnit
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.em
import androidx.compose.ui.unit.sp
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import kotlin.math.min
import kotlin.math.roundToInt

/*
 * The summary: a poster of the trip to share, in the four templates of the
 * web app (route, photos, ribbon, stats) and its three formats (story 9:16,
 * post 4:5, square). The photos are the trip's highlights from PhotoPick.kt
 * (the best of each stop first, no near-duplicates), each slot shaped to its
 * photo. Switching template moves the same photos to their new places with
 * the motion scheme's springs. Saving renders the poster at 1080 pixels wide
 * on the phone itself; nothing is uploaded.
 */

enum class Template(val label: String) { Route("Route"), Photos("Foto's"), Ribbon("Lint"), Stats("Cijfers") }

enum class Format(val label: String, val aspect: Float) { Story("Verhaal", 9f / 16f), Post("Post", 4f / 5f), Square("Vierkant", 1f) }

/**
 * The book, the summary or the km page, sliding in over the trip page. Back is the predictive gesture: the layer
 * follows the thumb to the right and shrinks a little while the trip page already shows under it, letting go slides
 * it away, pulling back puts it in place again (as ExtraOverSheet below). Its pages keep no back of their own.
 */
@Composable
fun TripExtras(trip: Trip, dark: Boolean, open: String?, onClose: () -> Unit) {
    val cs = MaterialTheme.colorScheme
    val scope = rememberCoroutineScope()
    val emphasized = remember { androidx.compose.animation.core.CubicBezierEasing(0.2f, 0f, 0f, 1f) }
    // The layer last opened, kept on screen while it slides away.
    var shown by remember { mutableStateOf(open) }
    val enter = remember { androidx.compose.animation.core.Animatable(if (open != null) 1f else 0f) }
    var back by remember { androidx.compose.runtime.mutableFloatStateOf(0f) }
    var leaving by remember { mutableStateOf(false) }
    // The book and the summary are full screen: never the navigation bar over them (AppCore.kt).
    Chrome.Immersive(shown != null)
    suspend fun slideAway() {
        androidx.compose.animation.core.animate(back, 1f, animationSpec = androidx.compose.animation.core.tween(((1f - back) * 350).toInt().coerceAtLeast(120), easing = androidx.compose.animation.core.LinearEasing)) { v, _ -> back = v }
    }
    LaunchedEffect(open) {
        if (open != null) {
            if (shown == open && !leaving) return@LaunchedEffect
            shown = open; back = 0f; leaving = false
            enter.snapTo(0f)
            enter.animateTo(1f, androidx.compose.animation.core.tween(350, easing = emphasized))
        } else if (shown != null) {
            // Closed by the page's own button, or from outside: the same way out as back.
            leaving = true
            slideAway()
            shown = null; back = 0f; leaving = false
        }
    }
    val close: () -> Unit = {
        if (!leaving && shown != null) {
            leaving = true
            scope.launch { slideAway(); onClose() }
        }
    }
    // Before the content, so a layer inside it (a photo in the viewer, a menu) still closes first. Letting go hands the
    // slide to [close], in a coroutine of its own: this handler turns itself off as the layer leaves, and that would
    // stop a slide running in here halfway and put the layer back.
    androidx.activity.compose.PredictiveBackHandler(enabled = open != null && !leaving) { events ->
        try {
            events.collect { back = it.progress }
            close()
        } catch (e: kotlin.coroutines.cancellation.CancellationException) {
            kotlinx.coroutines.withContext(kotlinx.coroutines.NonCancellable) {
                androidx.compose.animation.core.animate(back, 0f, animationSpec = androidx.compose.animation.core.tween(200)) { v, _ -> back = v }
            }
            throw e
        }
    }
    val which = shown ?: return
    Box(
        Modifier.fillMaxSize().graphicsLayer {
            if (back == 0f) {
                translationX = size.width / 3f * (1f - enter.value)
                alpha = enter.value
            } else {
                // Going back the layer leaves all the way, speeding up, and shrinks a little, as a page does.
                val t = back
                translationX = size.width * t * t * t
                val k = 1f - 0.15f * emphasized.transform(t); scaleX = k; scaleY = k
            }
        }.background(cs.background),
    ) {
        androidx.compose.runtime.key(which) {
            when (which) {
                "book" -> PhotoBook(trip, dark, onBack = close)
                "summary" -> SummaryScreen(trip, dark, onBack = close)
                "posters" -> SummaryScreen(trip, dark, onBack = close, exportAll = true)
                "reach" -> ReachPage(trip, dark, onBack = close)
            }
        }
    }
}

/**
 * The photo book or the summary opened from people and sharing: a full-screen layer in a window of its
 * own, above the people sheet, which stays open underneath at its own scroll position. Back closes only
 * this layer, and the predictive gesture slides it away the way a page over a page goes (SlideHost), so
 * the people sheet already shows while you swipe.
 */
@Composable
fun ExtraOverSheet(trip: Trip, dark: Boolean, which: String, onClose: () -> Unit) {
    val cs = MaterialTheme.colorScheme
    val scope = rememberCoroutineScope()
    val emphasized = remember { androidx.compose.animation.core.CubicBezierEasing(0.2f, 0f, 0f, 1f) }
    val enter = remember { androidx.compose.animation.core.Animatable(0f) }
    var back by remember { androidx.compose.runtime.mutableFloatStateOf(0f) }
    var leaving by remember { mutableStateOf(false) }
    LaunchedEffect(Unit) { enter.animateTo(1f, androidx.compose.animation.core.tween(350, easing = emphasized)) }
    val close: () -> Unit = {
        if (!leaving) {
            leaving = true
            scope.launch {
                androidx.compose.animation.core.animate(back, 1f, animationSpec = androidx.compose.animation.core.tween(((1f - back) * 350).toInt().coerceAtLeast(120), easing = androidx.compose.animation.core.LinearEasing)) { v, _ -> back = v }
                onClose()
            }
        }
    }
    androidx.compose.ui.window.Dialog(
        onDismissRequest = close,
        properties = androidx.compose.ui.window.DialogProperties(usePlatformDefaultWidth = false, decorFitsSystemWindows = false, dismissOnClickOutside = false),
    ) {
        // The window itself: no dim, no window animation of its own, bars in the page's colours.
        val view = androidx.compose.ui.platform.LocalView.current
        androidx.compose.runtime.SideEffect {
            (view.parent as? androidx.compose.ui.window.DialogWindowProvider)?.window?.let { w ->
                w.setDimAmount(0f)
                w.setWindowAnimations(0)
                w.setLayout(android.view.ViewGroup.LayoutParams.MATCH_PARENT, android.view.ViewGroup.LayoutParams.MATCH_PARENT)
                // Edge to edge like the app itself: the page runs under the status bar and the gesture bar.
                androidx.core.view.WindowCompat.setDecorFitsSystemWindows(w, false)
                // Without this the window's decor paints black strips behind the bars.
                w.addFlags(android.view.WindowManager.LayoutParams.FLAG_DRAWS_SYSTEM_BAR_BACKGROUNDS)
                @Suppress("DEPRECATION") run { w.statusBarColor = android.graphics.Color.TRANSPARENT; w.navigationBarColor = android.graphics.Color.TRANSPARENT }
                if (android.os.Build.VERSION.SDK_INT >= 28) w.attributes = w.attributes.apply { layoutInDisplayCutoutMode = android.view.WindowManager.LayoutParams.LAYOUT_IN_DISPLAY_CUTOUT_MODE_SHORT_EDGES }
                // A dialog window keeps clear of the system bars by itself; this one may not.
                if (android.os.Build.VERSION.SDK_INT >= 30) w.attributes = w.attributes.apply { fitInsetsTypes = 0 }
                if (android.os.Build.VERSION.SDK_INT >= 29) w.isNavigationBarContrastEnforced = false
                androidx.core.view.WindowCompat.getInsetsController(w, view).apply {
                    isAppearanceLightStatusBars = !dark
                    isAppearanceLightNavigationBars = !dark
                }
            }
        }
        Box(
            Modifier.fillMaxSize().graphicsLayer {
                if (back == 0f) {
                    translationX = size.width / 3f * (1f - enter.value)
                    alpha = enter.value
                } else {
                    // Going back the layer leaves all the way, speeding up, and shrinks a little, as a page does.
                    val t = back
                    translationX = size.width * t * t * t
                    val k = 1f - 0.15f * emphasized.transform(t); scaleX = k; scaleY = k
                }
            }.background(cs.background),
        ) {
            when (which) {
                "book" -> PhotoBook(trip, dark, onBack = close)
                else -> SummaryScreen(trip, dark, onBack = close)
            }
        }
        // After the content, so it comes before the book's and the summary's own back (a photo open in the viewer still closes first).
        androidx.activity.compose.PredictiveBackHandler(enabled = !leaving) { events ->
            try {
                events.collect { back = it.progress }
                close()
            } catch (e: kotlin.coroutines.cancellation.CancellationException) {
                kotlinx.coroutines.withContext(kotlinx.coroutines.NonCancellable) {
                    androidx.compose.animation.core.animate(back, 0f, animationSpec = androidx.compose.animation.core.tween(200)) { v, _ -> back = v }
                }
                throw e
            }
        }
    }
}

@OptIn(ExperimentalSharedTransitionApi::class)
private val LocalPosterShared = compositionLocalOf<Pair<SharedTransitionScope, AnimatedVisibilityScope>?> { null }

/**
 * Moves with the same key across templates, drawn where it is (not in the overlay above the page, where no
 * clip holds and a full-bleed photo would cover the words): the poster's rounded corners and a photo's own
 * (clipped inside, PosterPhoto) stay for the whole move.
 */
@OptIn(ExperimentalSharedTransitionApi::class)
private fun Modifier.posterShared(key: String): Modifier = composed {
    val pair = LocalPosterShared.current ?: return@composed this
    with(pair.first) {
        val state = rememberSharedContentState(key)
        val move: androidx.compose.animation.BoundsTransform = androidx.compose.animation.BoundsTransform { _, _ -> androidx.compose.animation.core.spring(0.8f, 380f) }
        // Drawn in its place, not above the page: inside the poster's rounded clip, under the words over it.
        this@composed.sharedBounds(state, pair.second, boundsTransform = move, renderInOverlayDuringTransition = false)
    }
}

data class PosterData(
    val trip: Trip,
    val picked: Picked,
    val dark: Boolean,
    val accent: Color,
    val facts: List<Pair<String, String>>,
    /** The best photo of each stop, in the order of the stops. */
    val perStop: List<Pair<Int, Rated>>,
    /** The line under the title as chosen: null is the poster's own, "" is none. */
    val sub: String? = null,
    val logo: Boolean = true,
    val weather: Weather? = null,
)

/** A tapped photo on the poster: the photos chosen by hand, and what a tap does (null when it should do nothing). */
private val LocalPosterSwap = compositionLocalOf<Pair<Map<String, Rated>, ((Rated) -> Unit)?>> { emptyMap<String, Rated>() to null }

@OptIn(ExperimentalSharedTransitionApi::class)
@Composable
fun SummaryScreen(trip: Trip, dark: Boolean, onBack: () -> Unit, exportAll: Boolean = false) {
    val cs = MaterialTheme.colorScheme
    val (picked, reading) = rememberPicked(trip)
    var template by remember { mutableStateOf(Template.Route) }
    var format by remember { mutableStateOf(Format.Post) }
    var options by remember { mutableStateOf(SummaryOptions()) }
    var optionsOpen by remember { mutableStateOf(false) }
    var versionsOpen by remember { mutableStateOf(false) }
    val overrides = remember { androidx.compose.runtime.mutableStateMapOf<String, Rated>() }
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    var saved by remember { mutableStateOf<Uri?>(null) }
    // A save, a share or a version waits for its pages to be drawn off screen (PosterCapture below).
    var capturing by remember { mutableStateOf<String?>(null) }
    var drawn by remember { mutableStateOf(0 to 0) }
    var note by remember { mutableStateOf<Pair<String, Boolean>?>(null) }
    var exportStep by remember { mutableStateOf(0) }
    // Back is the host's predictive gesture (TripExtras, ExtraOverSheet), not a plain handler here.
    val savedVersion = stringResource(R.string.summary_saved_version)
    val saveFailed = stringResource(R.string.summary_save_failed)

    Box(Modifier.fillMaxSize().background(cs.background)) {
        Column(Modifier.fillMaxSize()) {
            Spacer(Modifier.windowInsetsTopHeight(WindowInsets.statusBars))
            Row(Modifier.fillMaxWidth().padding(horizontal = 12.dp, vertical = 6.dp), verticalAlignment = Alignment.CenterVertically) {
                Box(Modifier.size(48.dp).clip(CircleShape).background(cs.button).clickable(onClick = onBack), contentAlignment = Alignment.Center) {
                    LineIcon(listOf(P("M19 12H5"), P("m12 19-7-7 7-7")), cs.onButton, size = 22.dp, stroke = 2.2f)
                }
                Column(Modifier.weight(1f).padding(horizontal = 14.dp)) {
                    Text(betaTitle(stringResource(R.string.summary_title), cs.onSurfaceVariant, 13.sp), style = TextStyle(fontFamily = Outfit, fontWeight = FontWeight(650), fontSize = 22.sp, color = cs.onSurface))
                    Text(trip.title, maxLines = 1, overflow = TextOverflow.Ellipsis, style = TextStyle(fontFamily = Inter, fontWeight = FontWeight(500), fontSize = 13.sp, color = cs.onSurfaceVariant))
                }
                // The versions on the server and the choices, as two round buttons joined into one group.
                if (trip.remoteId != null && !LocalMode.on) Box(Modifier.size(48.dp).clip(RoundedCornerShape(topStart = 24.dp, bottomStart = 24.dp, topEnd = 8.dp, bottomEnd = 8.dp)).background(cs.button).clickable { versionsOpen = true }, contentAlignment = Alignment.Center) {
                    LineIcon(listOf(P("M9 6h12"), P("M9 12h12"), P("M9 18h12"), C(4.5f, 6f, 1.2f), C(4.5f, 12f, 1.2f), C(4.5f, 18f, 1.2f)), cs.onButton, size = 21.dp, stroke = 2.1f)
                }
                Spacer(Modifier.width(3.dp))
                Box(Modifier.size(48.dp).clip(if (trip.remoteId != null && !LocalMode.on) RoundedCornerShape(topStart = 8.dp, bottomStart = 8.dp, topEnd = 24.dp, bottomEnd = 24.dp) else CircleShape).background(cs.button).clickable { optionsOpen = true }, contentAlignment = Alignment.Center) {
                    LineIcon(Glyphs.pencil, cs.onButton, size = 21.dp, stroke = 2.1f)
                }
            }

            // From reading to the poster in one fade, nothing jumping.
            androidx.compose.animation.Crossfade(picked, Modifier.weight(1f).fillMaxWidth(), animationSpec = MaterialTheme.motionScheme.defaultEffectsSpec(), label = "summary") { picked ->
                if (picked == null) {
                    Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) { Reading(reading, stringResource(R.string.summary_reading)) }
                } else Column(Modifier.fillMaxSize()) {
                    // Every photo any template or format can show, fetched ahead, so switching shows them at once.
                    val loader = LocalPhotoLoader.current
                    val held = remember(picked) { androidx.compose.runtime.mutableStateMapOf<String, Bitmap>() }
                    suspend fun hold(list: List<Rated>) {
                        if (loader != null) list.distinctBy { it.photo.id }.filter { it.photo.scene == null && "${it.photo.id}/${PhotoSize.Preview.name}" !in held }
                            .forEach { r -> loader.load(r.photo.id, PhotoSize.Preview)?.let { held["${r.photo.id}/${PhotoSize.Preview.name}"] = it } }
                    }
                    LaunchedEffect(picked) { hold(listOfNotNull(picked.cover) + picked.highlights) }
                    val posterDark = options.dark ?: dark
                    // The trip cut to the part asked for, and the line under the title as chosen (SummaryExtras.kt).
                    val cut = remember(picked, options.scope, options.from, options.to) { scoped(trip, picked, options) }
                    val weather by androidx.compose.runtime.produceState<Weather?>(null, options.weather, cut.first.start, cut.first.days) {
                        value = if (options.weather) weatherFor(cut.first) else null
                    }
                    fun dataFor(t: Trip, p: Picked) = PosterData(
                        t, p, posterDark, legibleColor(trip.color, posterDark), scopedFacts(t, p),
                        perStop = p.highlights.filter { it.stop != null }.groupBy { it.stop!! }
                            .map { (i, l) -> i to l.maxBy { it.showScore } }.filter { it.first < t.stops.size || t.stops === trip.stops }.sortedBy { it.first },
                        sub = subtitleFor(t, options), logo = options.logo, weather = weather,
                    )
                    val data = remember(cut, posterDark, options, weather) { dataFor(cut.first, cut.second) }
                    // A series: the chosen poster, a page per stop where you slept with its own photos, and the numbers.
                    val pages: List<Pair<Template, PosterData>> = remember(data, options.series, template) {
                        if (!options.series) listOf(template to data) else buildList {
                            add(template to data)
                            seriesStops(cut.first).forEach { st -> val (t, p) = stopPage(cut.first, cut.second, st, options); add(Template.Photos to dataFor(t, p).copy(sub = "${st.flag} ${st.dates}")) }
                            add(Template.Stats to data)
                        }.take(12)
                    }
                    LaunchedEffect(pages) { pages.forEach { (_, d) -> hold(listOfNotNull(d.picked.cover) + d.picked.highlights.take(8)) } }
                    val pool = remember(cut) { (cut.second.highlights + cut.second.days.flatMap { it.photos }).distinctBy { it.photo.id }.sortedByDescending { it.showScore } }
                    val swap: (Rated) -> Unit = { r ->
                        val now = overrides[r.photo.id] ?: r
                        val taken = overrides.values.map { it.photo.id }.toSet()
                        val start = pool.indexOfFirst { it.photo.id == now.photo.id }
                        val next = (1..pool.size).map { pool[(start + it).mod(pool.size)] }.firstOrNull { it.photo.id !in taken && it.photo.id != now.photo.id }
                        if (next != null) { overrides[r.photo.id] = next; saved = null; scope.launch { hold(listOf(next)) } }
                    }
                    CompositionLocalProvider(LocalHeldPhotos provides held) {
                    BoxWithConstraints(Modifier.weight(1f).fillMaxWidth().padding(vertical = 8.dp), contentAlignment = Alignment.Center) {
                        val boxW = maxWidth; val boxH = maxHeight
                        val pagerState = androidx.compose.foundation.pager.rememberPagerState { pages.size }
                        androidx.compose.foundation.pager.HorizontalPager(pagerState, Modifier.fillMaxSize(), userScrollEnabled = pages.size > 1) { pageIndex ->
                        Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
                        SharedTransitionLayout {
                            val motion = MaterialTheme.motionScheme
                            val (pt, pd) = pages[pageIndex.coerceIn(0, pages.lastIndex)]
                            AnimatedContent(
                                Triple(pt, format, pd),
                                transitionSpec = {
                                    // No clip while the size changes: it would cut the poster's rounded corners straight.
                                    ((fadeIn(motion.defaultEffectsSpec()) + scaleIn(motion.defaultSpatialSpec(), initialScale = 0.97f)) togetherWith
                                        fadeOut(motion.fastEffectsSpec())) using androidx.compose.animation.SizeTransform(clip = false)
                                },
                                contentKey = { it.first to it.second },
                                label = "poster",
                            ) { (t, f, d) ->
                                val pw = min(boxW.value - 40f, boxH.value * f.aspect).dp
                                CompositionLocalProvider(
                                    LocalPosterShared provides (this@SharedTransitionLayout to this@AnimatedContent),
                                    LocalPosterSwap provides (overrides to swap),
                                ) {
                                    Box(
                                        Modifier.width(pw).aspectRatio(f.aspect)
                                            .clip(RoundedCornerShape(18.dp))
                                            .border(1.dp, cs.outlineVariant, RoundedCornerShape(18.dp)),
                                    ) { Poster(t, f, d) }
                                }
                            }
                        }
                        }
                        }
                    }
                    }
                    Text(
                        stringResource(R.string.summary_swap_hint) + if (pages.size > 1) "  " + pluralStringResource(R.plurals.summary_pages, pages.size, pages.size) else "",
                        style = TextStyle(fontFamily = Inter, fontWeight = FontWeight(500), fontSize = 12.5.sp, color = cs.onSurfaceVariant),
                        modifier = Modifier.align(Alignment.CenterHorizontally).padding(bottom = 6.dp),
                    )
                    val tplNames = listOf(stringResource(R.string.summary_tpl_route), stringResource(R.string.summary_tpl_photos), stringResource(R.string.summary_tpl_ribbon), stringResource(R.string.summary_tpl_stats))
                    val fmtNames = listOf(stringResource(R.string.summary_fmt_story), stringResource(R.string.summary_fmt_post), stringResource(R.string.summary_fmt_square))
                    Choices(Template.entries, template, { tplNames[it.ordinal] }, { template = it; saved = null }, Modifier.padding(horizontal = 16.dp))
                    Choices(Format.entries, format, { fmtNames[it.ordinal] }, { format = it; saved = null }, Modifier.padding(horizontal = 16.dp, vertical = 8.dp))
                    Row(Modifier.fillMaxWidth().padding(horizontal = 16.dp).padding(bottom = 6.dp), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        BigButton(stringResource(if (saved != null) R.string.summary_saved else R.string.summary_save), Glyphs.download, tonal = true, Modifier.weight(1f)) {
                            if (capturing == null) capturing = "save"
                        }
                        BigButton(stringResource(R.string.summary_share), Glyphs.share, tonal = false, Modifier.weight(1f)) {
                            if (capturing == null) capturing = "share"
                        }
                    }
                    if (trip.remoteId != null && !LocalMode.on) androidx.compose.material3.TextButton(
                        onClick = { if (capturing == null) capturing = "version" },
                        modifier = Modifier.align(Alignment.CenterHorizontally),
                    ) {
                        Text(
                            if (capturing != null && drawn.second > 0) stringResource(R.string.summary_drawing, drawn.first, drawn.second) else stringResource(R.string.summary_save_version),
                            style = TextStyle(fontFamily = Outfit, fontWeight = FontWeight(600), fontSize = 15.sp),
                        )
                    }
                    Note(note?.first, error = note?.second == true)
                    LaunchedEffect(note) { if (note != null) { kotlinx.coroutines.delay(2600); note = null } }

                    // The pages drawn off screen at 1080 wide, then saved, shared or kept as a version.
                    val action = capturing
                    if (action != null) CompositionLocalProvider(LocalHeldPhotos provides held, LocalPosterSwap provides (overrides to null)) {
                        PosterCapture(pages, format, onProgress = { a, b -> drawn = a to b }) { bitmaps ->
                            capturing = null; drawn = 0 to 0
                            scope.launch {
                                when (action) {
                                    "save" -> { saved = bitmaps.mapIndexed { i, b -> savePoster(context, b, trip, template, i) }.firstOrNull() }
                                    "share" -> {
                                        val uris = bitmaps.mapIndexedNotNull { i, b -> savePoster(context, b, trip, template, i) }
                                        saved = uris.firstOrNull()
                                        if (uris.isNotEmpty()) context.startActivity(
                                            Intent.createChooser(
                                                (if (uris.size == 1) Intent(Intent.ACTION_SEND).putExtra(Intent.EXTRA_STREAM, uris[0]) else Intent(Intent.ACTION_SEND_MULTIPLE).putParcelableArrayListExtra(Intent.EXTRA_STREAM, ArrayList(uris)))
                                                    .setType("image/png").addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION),
                                                trip.title,
                                            ),
                                        )
                                    }
                                    "export" -> {
                                        val name = "${if (options.dark == true) "donker" else "licht"}-${template.ordinal + 1}${template.name}-${format.ordinal + 1}${format.name}.png"
                                        withContext(Dispatchers.IO) {
                                            java.io.File(context.getExternalFilesDir("posters"), name).outputStream().use { bitmaps.first().compress(Bitmap.CompressFormat.PNG, 100, it) }
                                        }
                                        exportStep++
                                    }
                                    else -> {
                                        val range = scopeRange(trip, options)
                                        val label = if (range == null) "" else cut.first.dates
                                        note = runCatching {
                                            SummaryRemote.save(trip, summaryName(trip.title, label), template, label, options.spec(template, format), bitmaps)
                                        }.fold({ savedVersion to false }, { (it.message ?: saveFailed) to true })
                                    }
                                }
                            }
                        }
                    }
                    // adb (--es page posters): every template, format and theme drawn into the app's own files, nothing sent.
                    if (exportAll) {
                        val combos = remember { listOf(false, true).flatMap { d -> Template.entries.flatMap { t -> Format.entries.map { f -> Triple(d, t, f) } } } }
                        LaunchedEffect(exportStep) {
                            val c = combos.getOrNull(exportStep) ?: return@LaunchedEffect
                            options = options.copy(dark = c.first); template = c.second; format = c.third
                            kotlinx.coroutines.delay(3500)
                            capturing = "export"
                        }
                    }
                    if (optionsOpen) SummaryOptionsSheet(trip, options, { options = it; saved = null }, onDismiss = { optionsOpen = false })
                    // Another part of the trip: the hand-picked photos start over.
                    LaunchedEffect(cut) { overrides.clear() }
                }
            }
            Spacer(Modifier.windowInsetsBottomHeight(WindowInsets.navigationBars))
        }
        if (versionsOpen) SummaryVersionsSheet(trip, onDismiss = { versionsOpen = false })
    }
}

/**
 * Draws each page off screen at 1080 pixels wide, one after another, and hands over the pictures. The pages are
 * laid out at their real size but only recorded, never drawn on screen.
 */
@Composable
private fun PosterCapture(pages: List<Pair<Template, PosterData>>, format: Format, onProgress: (Int, Int) -> Unit, onDone: (List<Bitmap>) -> Unit) {
    val layer = rememberGraphicsLayer()
    var index by remember { mutableStateOf(0) }
    val out = remember { mutableListOf<Bitmap>() }
    val widthDp = 360f
    LaunchedEffect(index) {
        if (index >= pages.size) { onDone(out.toList()); return@LaunchedEffect }
        onProgress(index + 1, pages.size)
        androidx.compose.runtime.withFrameNanos { }
        androidx.compose.runtime.withFrameNanos { }
        kotlinx.coroutines.delay(if (pages[index].first == Template.Photos) 250 else 900)
        out += layer.toImageBitmap().asAndroidBitmap().let { if (it.config == Bitmap.Config.HARDWARE) it.copy(Bitmap.Config.ARGB_8888, false) else it }
        index++
    }
    val (t, d) = pages.getOrNull(index) ?: return
    Box(Modifier.size(0.dp)) {
        CompositionLocalProvider(LocalDensity provides androidx.compose.ui.unit.Density(1080f / widthDp, 1f)) {
            Box(Modifier.requiredSize(widthDp.dp, (widthDp / format.aspect).dp).drawWithContent { layer.record { this@drawWithContent.drawContent() } }) {
                Poster(t, format, d)
            }
        }
    }
}

@Composable
private fun <T> Choices(items: List<T>, selected: T, label: (T) -> String, onPick: (T) -> Unit, modifier: Modifier = Modifier) {
    val cs = MaterialTheme.colorScheme
    val haptics = rememberHaptics()
    Row(modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(ButtonGroupDefaults.ConnectedSpaceBetween)) {
        items.forEachIndexed { i, item ->
            ToggleButton(
                checked = item == selected,
                onCheckedChange = { if (item != selected) haptics(Haptic.Tick); onPick(item) },
                modifier = Modifier.weight(1f).height(46.dp),
                shapes = when (i) {
                    0 -> ButtonGroupDefaults.connectedLeadingButtonShapes()
                    items.lastIndex -> ButtonGroupDefaults.connectedTrailingButtonShapes()
                    else -> ButtonGroupDefaults.connectedMiddleButtonShapes()
                },
                colors = ToggleButtonDefaults.toggleButtonColors(
                    containerColor = cs.surfaceContainerHighest,
                    contentColor = cs.onSurfaceVariant,
                    checkedContainerColor = cs.primary,
                    checkedContentColor = cs.onPrimary,
                ),
            ) { Text(label(item), maxLines = 1, overflow = TextOverflow.Ellipsis, style = TextStyle(fontFamily = Outfit, fontWeight = FontWeight(600), fontSize = 14.sp)) }
        }
    }
}

@Composable
private fun BigButton(label: String, glyph: List<Shape24>, tonal: Boolean, modifier: Modifier, onClick: () -> Unit) {
    val cs = MaterialTheme.colorScheme
    val source = remember { MutableInteractionSource() }
    val pressed by source.collectIsPressedAsState()
    val radius by androidx.compose.animation.core.animateDpAsState(if (pressed) 14.dp else 28.dp, MaterialTheme.motionScheme.fastSpatialSpec(), label = "btn")
    val bg = if (tonal) secondaryButtonContainer() else cs.primary
    val fg = if (tonal) secondaryButtonInk() else cs.onPrimary
    Row(
        modifier.height(56.dp).clip(RoundedCornerShape(radius)).background(bg).clickable(source, ripple(), onClick = onClick),
        verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.Center,
    ) {
        LineIcon(glyph, fg, size = 20.dp, stroke = 2.2f)
        Text(label, style = TextStyle(fontFamily = Outfit, fontWeight = FontWeight(600), fontSize = 16.sp, color = fg), modifier = Modifier.padding(start = 10.dp))
    }
}

/** Into Pictures/MarkMySteps on the phone, where the share sheet can read it. */
private suspend fun savePoster(context: Context, bitmap: Bitmap, trip: Trip, template: Template, page: Int = 0): Uri? = withContext(Dispatchers.IO) {
    val values = ContentValues().apply {
        put(MediaStore.Images.Media.DISPLAY_NAME, "${trip.title} ${template.label} ${System.currentTimeMillis() / 1000}${if (page > 0) "-${page + 1}" else ""}.png")
        put(MediaStore.Images.Media.MIME_TYPE, "image/png")
        put(MediaStore.Images.Media.RELATIVE_PATH, "Pictures/MarkMySteps")
    }
    val uri = context.contentResolver.insert(MediaStore.Images.Media.EXTERNAL_CONTENT_URI, values) ?: return@withContext null
    context.contentResolver.openOutputStream(uri)?.use { bitmap.copy(Bitmap.Config.ARGB_8888, false).compress(Bitmap.CompressFormat.PNG, 100, it) }
    uri
}

// --- The posters ---

@Composable
private fun Dp.sp(): TextUnit = with(LocalDensity.current) { this@sp.toSp() }

private class Ink(val dark: Boolean) {
    val bg = if (dark) Color(0xFF0E1114) else Color.White
    val text = if (dark) Color(0xFFF1F3F5) else Color(0xFF1B2530)
    val soft = if (dark) Color(0xFFA2ACB6) else Color(0xFF5E6B77)
    val tile = if (dark) Color(0xFF1B1F24) else Color(0xFFF1EAE0)
}

@Composable
fun Poster(template: Template, format: Format, data: PosterData) {
    val ink = Ink(data.dark)
    BoxWithConstraints(Modifier.fillMaxSize().background(ink.bg)) {
        val u = maxWidth
        when (template) {
            Template.Route -> RoutePoster(data, format, u, ink)
            Template.Photos -> PhotosPoster(data, format, u)
            Template.Ribbon -> RibbonPoster(data, format, u, ink)
            Template.Stats -> StatsPoster(data, format, u)
        }
    }
}

@Composable
private fun PosterPhoto(r: Rated, modifier: Modifier, shape: androidx.compose.ui.graphics.Shape = androidx.compose.ui.graphics.RectangleShape) {
    // A photo swapped by hand shows in its place; a tap swaps it for the next one (SummaryExtras.kt).
    val (over, swap) = LocalPosterSwap.current
    val shown = over[r.photo.id] ?: r
    PhotoView(shown.photo, modifier.posterShared("s-${r.photo.id}").clip(shape).then(if (swap != null) Modifier.clickable { swap(r) } else Modifier), placeholder = Color(shown.look.average))
}

private fun monthLabel(trip: Trip) = "${DateText.longMonth(trip.month)} ${trip.year}"

private fun subtitle(trip: Trip): String {
    val stops = trip.stops
    return when {
        stops.isEmpty() -> trip.dates
        stops.map { it.flag }.distinct().size > 1 -> countryNames(stops)
        stops.size == 1 -> "${stops[0].flag} ${stops[0].name}"
        else -> "${stops[0].flag} " + Lang.text(R.string.summary_until, stops.first().name, stops.last().name)
    }
}

/** "Marokko en Spanje", from the stops' flags, in the order the trip went. */
private fun countryNames(stops: List<Stop>): String {
    val nl = java.util.Locale.forLanguageTag(Lang.current)
    val names = stops.map { it.flag }.distinct().mapNotNull { flag ->
        val cps = flag.codePoints().toArray()
        if (cps.size != 2) null else java.util.Locale.Builder().setRegion(cps.joinToString("") { (it - 0x1F1E6 + 'A'.code).toChar().toString() }).build().getDisplayCountry(nl)
    }
    return when (names.size) {
        0 -> ""
        1 -> names[0]
        else -> Lang.text(R.string.summary_and, names.dropLast(1).joinToString(", "), names.last())
    }
}

/** Logo and date along the top, the title, the subtitle and the numbers. */
@Composable
private fun Head(data: PosterData, u: Dp, ink: Ink, center: Boolean = false, onPhoto: Boolean = false) {
    val text = if (onPhoto) Color.White else ink.text
    val soft = if (onPhoto) Color.White.copy(alpha = 0.82f) else ink.soft
    Column(Modifier.fillMaxWidth(), horizontalAlignment = if (center) Alignment.CenterHorizontally else Alignment.Start) {
        Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
            if (data.logo) {
                LineIcon(Glyphs.logo, data.accent, size = u * 0.05f, stroke = 2.2f)
                Text("MarkMySteps", style = TextStyle(fontFamily = Outfit, fontWeight = FontWeight(700), fontSize = (u * 0.032f).sp(), color = text), modifier = Modifier.padding(start = u * 0.015f))
            }
            Spacer(Modifier.weight(1f))
            data.weather?.let { w ->
                LineIcon(w.glyph, soft, size = u * 0.042f, stroke = 2f)
                Text("${w.maxC}°", style = TextStyle(fontFamily = Inter, fontWeight = FontWeight(600), fontSize = (u * 0.03f).sp(), color = soft), modifier = Modifier.padding(start = u * 0.008f, end = u * 0.03f))
            }
            Text(monthLabel(data.trip), style = TextStyle(fontFamily = Inter, fontWeight = FontWeight(600), fontSize = (u * 0.03f).sp(), color = soft))
        }
        Text(
            data.trip.title, maxLines = 2, overflow = TextOverflow.Ellipsis, textAlign = if (center) TextAlign.Center else TextAlign.Start,
            // A long name gets a size smaller before it gets dots.
            autoSize = TextAutoSize.StepBased((u * 0.066f).sp(), (u * 0.095f).sp(), (u * 0.004f).sp()),
            style = TextStyle(fontFamily = Fraunces, fontWeight = FontWeight(600), lineHeight = 1.05.em, letterSpacing = (-0.01).em, color = text),
            modifier = Modifier.padding(top = u * 0.05f),
        )
        val line = data.sub ?: subtitle(data.trip)
        if (line.isNotBlank()) FlagText(
            line,
            style = TextStyle(fontFamily = Inter, fontWeight = FontWeight(500), fontSize = (u * 0.034f).sp(), color = soft),
            modifier = Modifier.padding(top = u * 0.012f),
        )
    }
}

@Composable
private fun InlineFacts(data: PosterData, u: Dp, ink: Ink, center: Boolean = false) {
    Row(Modifier.fillMaxWidth(), horizontalArrangement = if (center) Arrangement.spacedBy(u * 0.07f, Alignment.CenterHorizontally) else Arrangement.spacedBy(u * 0.07f)) {
        data.facts.forEach { (v, l) ->
            Column(horizontalAlignment = if (center) Alignment.CenterHorizontally else Alignment.Start) {
                Text(v, style = TextStyle(fontFamily = Outfit, fontWeight = FontWeight(700), fontSize = (u * 0.065f).sp(), letterSpacing = (-0.02).em, color = ink.text))
                Text(l, style = TextStyle(fontFamily = Inter, fontWeight = FontWeight(500), fontSize = (u * 0.028f).sp(), color = ink.soft))
            }
        }
    }
}

/** Head, the route on the globe with a card of the stops, and a row of photos. */
@Composable
private fun RoutePoster(data: PosterData, format: Format, u: Dp, ink: Ink) {
    val m = u * 0.065f
    Column(Modifier.fillMaxSize().padding(m)) {
        Head(data, u, ink)
        Spacer(Modifier.height(u * 0.04f))
        InlineFacts(data, u, ink)
        BoxWithConstraints(Modifier.padding(top = u * 0.05f).fillMaxWidth().weight(1f).clip(RoundedCornerShape(u * 0.05f))) {
            val card = format != Format.Square
            // The route fills the part of the panel beside the card of stops.
            TripMap(data.trip, data.dark, Modifier.fillMaxSize(), fill = 0.8f, frameW = if (card) 0.6f else 1f, shiftX = if (card) 0.2f else 0f, borders = true)
            if (card) Column(
                Modifier.padding(u * 0.03f).widthIn(max = u * 0.42f).clip(RoundedCornerShape(u * 0.035f)).background(ink.bg.copy(alpha = 0.88f)).padding(horizontal = u * 0.035f, vertical = u * 0.025f),
                verticalArrangement = Arrangement.spacedBy(u * 0.012f),
            ) {
                data.trip.stops.take(6).forEachIndexed { i, s ->
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        StopBadge(i, data.accent, u * 0.045f)
                        Text(s.name, maxLines = 1, overflow = TextOverflow.Ellipsis, style = TextStyle(fontFamily = Outfit, fontWeight = FontWeight(600), fontSize = (u * 0.03f).sp(), color = ink.text), modifier = Modifier.padding(start = u * 0.02f))
                    }
                }
            }
        }
        // Three different places where there are, the best of each.
        val photos = (data.perStop.map { it.second }.sortedByDescending { it.showScore } + data.picked.highlights.sortedByDescending { it.showScore })
            .distinct().take(3).sortedBy { it.photo.takenAt }
        // A square has no height to spare: there the route gets it all.
        if (photos.isNotEmpty() && format != Format.Square) {
            val weights = photos.map { it.aspect.coerceIn(0.7f, 1.5f) }
            val h = (u - m * 2 - u * 0.02f * (photos.size - 1)) / weights.sum()
            Row(Modifier.padding(top = u * 0.03f).fillMaxWidth().height(h), horizontalArrangement = Arrangement.spacedBy(u * 0.02f)) {
                photos.forEachIndexed { i, r -> PosterPhoto(r, Modifier.weight(weights[i]).fillMaxHeight(), RoundedCornerShape(u * 0.03f)) }
            }
        }
    }
}

/** Only photos, edge to edge, each in a slot of its own shape, the title over the bottom. */
@Composable
private fun PhotosPoster(data: PosterData, format: Format, u: Dp) {
    val count = when (format) { Format.Story -> 6; Format.Post -> 5; Format.Square -> 4 }
    val photos = remember(data, format) { data.picked.highlights.sortedByDescending { it.showScore }.take(count).sortedBy { it.photo.takenAt } }
    val layout = remember(photos, format) { if (photos.isEmpty()) null else arrange(photos.map { it.aspect }, format.aspect, gap = 0.008f) }
    val h = u / format.aspect
    Box(Modifier.fillMaxSize()) {
        layout?.slots?.forEach { s ->
            PosterPhoto(photos[s.index], Modifier.offset(x = u * s.x, y = h * s.y).size(u * s.w, h * s.h))
        }
        Box(Modifier.fillMaxSize().background(Brush.verticalGradient(0.55f to Color.Transparent, 1f to Color(0xCC000000))))
        Box(Modifier.fillMaxWidth().height(u * 0.2f).background(Brush.verticalGradient(listOf(Color(0x66000000), Color.Transparent))))
        Row(Modifier.fillMaxWidth().padding(u * 0.06f), verticalAlignment = Alignment.CenterVertically) {
            if (data.logo) {
                LineIcon(Glyphs.logo, Color.White, size = u * 0.05f, stroke = 2.2f)
                Text("MarkMySteps", style = TextStyle(fontFamily = Outfit, fontWeight = FontWeight(700), fontSize = (u * 0.032f).sp(), color = Color.White), modifier = Modifier.padding(start = u * 0.015f))
            }
            Spacer(Modifier.weight(1f))
            data.weather?.let { w ->
                LineIcon(w.glyph, Color.White, size = u * 0.045f, stroke = 2f)
                Text("${w.maxC}°", style = TextStyle(fontFamily = Inter, fontWeight = FontWeight(650), fontSize = (u * 0.032f).sp(), color = Color.White), modifier = Modifier.padding(start = u * 0.01f))
            }
        }
        Column(Modifier.align(Alignment.BottomStart).padding(u * 0.065f)) {
            val line = data.sub ?: subtitle(data.trip)
            if (line.isNotBlank()) FlagText(line.uppercase(), style = TextStyle(fontFamily = Inter, fontWeight = FontWeight(650), fontSize = (u * 0.03f).sp(), letterSpacing = 0.08.em, color = Color.White.copy(alpha = 0.85f)))
            Text(
                data.trip.title, maxLines = 2, overflow = TextOverflow.Ellipsis,
                style = TextStyle(fontFamily = Fraunces, fontWeight = FontWeight(600), fontSize = (u * 0.1f).sp(), lineHeight = (u * 0.105f).sp(), color = Color.White),
                modifier = Modifier.padding(top = u * 0.01f),
            )
            Text(data.facts.joinToString("  ·  ") { "${it.first} ${it.second}" }, style = TextStyle(fontFamily = Inter, fontWeight = FontWeight(500), fontSize = (u * 0.032f).sp(), color = Color.White.copy(alpha = 0.85f)), modifier = Modifier.padding(top = u * 0.015f))
        }
    }
}

/** Centred: the numbers and a photo per stop, over the map of the trip with its route framed in the open middle. */
@Composable
private fun RibbonPoster(data: PosterData, format: Format, u: Dp, ink: Ink) {
    val m = u * 0.065f
    val stops = data.perStop.take(if (format == Format.Square) 3 else 4)
    // Where the words end and the photos begin, so the route can sit in the open band between them.
    var boxTop by remember { mutableStateOf(0f) }
    var wordsEnd by remember { mutableStateOf(0f) }
    var photosTop by remember { mutableStateOf(0f) }
    BoxWithConstraints(Modifier.fillMaxSize().onGloballyPositioned { boxTop = it.positionInRoot().y }) {
        val full = constraints.maxHeight.toFloat()
        val top = (wordsEnd - boxTop).takeIf { wordsEnd > 0f } ?: (full * 0.32f)
        val bottom = (photosTop - boxTop).takeIf { photosTop > 0f } ?: (full * 0.72f)
        val band = ((bottom - top) / full).coerceIn(0.15f, 1f)
        val mid = (top + bottom) / 2f / full - 0.5f
        TripMap(data.trip, data.dark, Modifier.fillMaxSize(), fill = 0.76f, frameH = band, shiftY = mid)
        // The words on calm ground: the map fades out under them (a flight line would run through the title).
        Box(Modifier.fillMaxSize().background(Brush.verticalGradient(0f to ink.bg.copy(alpha = 0.92f), (top / full * 0.7f).coerceIn(0.05f, 0.9f) to ink.bg.copy(alpha = 0.7f), (top / full).coerceIn(0.1f, 0.95f) to Color.Transparent)))
        Column(Modifier.fillMaxSize().padding(m), horizontalAlignment = Alignment.CenterHorizontally) {
            Column(Modifier.onGloballyPositioned { c -> wordsEnd = c.positionInRoot().y + c.size.height }) {
                Head(data, u, ink, center = true)
                // A square keeps the open middle for the route: no numbers there.
                if (format != Format.Square) {
                    Spacer(Modifier.height(u * 0.04f))
                    InlineFacts(data, u, ink, center = true)
                }
            }
            Spacer(Modifier.weight(1f))
            val grid = format == Format.Story && stops.size == 4
            val rows = if (grid) stops.chunked(2) else listOf(stops)
            Column(Modifier.onGloballyPositioned { c -> photosTop = c.positionInRoot().y }, verticalArrangement = Arrangement.spacedBy(u * 0.025f)) {
                rows.forEach { row ->
                    Row(horizontalArrangement = Arrangement.spacedBy(u * 0.025f)) {
                        row.forEach { (i, r) ->
                            Column(Modifier.weight(1f)) {
                                PosterPhoto(r, Modifier.fillMaxWidth().aspectRatio(if (grid) 1.25f else if (format == Format.Square) 1.15f else 0.8f), RoundedCornerShape(u * 0.03f))
                                Row(Modifier.padding(top = u * 0.015f), verticalAlignment = Alignment.CenterVertically) {
                                    StopBadge(i, data.accent, u * 0.04f)
                                    Text(data.trip.stops[i].name, maxLines = 1, overflow = TextOverflow.Ellipsis, style = TextStyle(fontFamily = Outfit, fontWeight = FontWeight(600), fontSize = (u * 0.028f).sp(), color = ink.text), modifier = Modifier.padding(start = u * 0.015f))
                                }
                            }
                        }
                    }
                }
            }
        }
    }
}

/** One photo full-bleed, the route as a small globe, and the numbers big. */
@Composable
private fun StatsPoster(data: PosterData, format: Format, u: Dp) {
    val hero = data.picked.cover ?: data.picked.highlights.firstOrNull()
    // A square has less height: smaller numbers and title, so the flags still fit.
    val k = if (format == Format.Square) 0.78f else 1f
    // A square starts its words higher: the dark comes in earlier.
    val g = if (format == Format.Square) 0.72f else 1f
    Box(Modifier.fillMaxSize()) {
        if (hero != null) PosterPhoto(hero, Modifier.fillMaxSize())
        Box(Modifier.fillMaxSize().background(Brush.verticalGradient(0f to Color(0x73000000), 0.22f * g to Color(0x10000000), 0.42f * g to Color(0x66000000), 0.7f * g to Color(0xB3000000), 1f to Color(0xEB000000))))
        Column(Modifier.fillMaxSize().padding(u * 0.065f)) {
            // The logo in the corner, as far from the top as from the side; the small map beside it, also at the top.
            Row(verticalAlignment = Alignment.Top) {
                if (data.logo) Row(verticalAlignment = Alignment.CenterVertically) {
                    LineIcon(Glyphs.logo, Color.White, size = u * 0.075f, stroke = 2.2f)
                    Text("MarkMySteps", style = TextStyle(fontFamily = Outfit, fontWeight = FontWeight(700), fontSize = (u * 0.05f).sp(), color = Color.White), modifier = Modifier.padding(start = u * 0.02f))
                }
                Spacer(Modifier.weight(1f))
                Box(Modifier.size(u * 0.2f).clip(CircleShape)) {
                    TripMap(data.trip, true, Modifier.fillMaxSize(), fill = 0.62f, routeWidth = 2f, stops = false)
                }
            }
            Spacer(Modifier.weight(1f))
            Text(
                data.trip.title, maxLines = 2, overflow = TextOverflow.Ellipsis,
                style = TextStyle(fontFamily = Fraunces, fontWeight = FontWeight(600), fontSize = (u * 0.1f * k).sp(), lineHeight = (u * 0.105f * k).sp(), color = Color.White),
            )
            // The flags go with the countries: beside "landen" when there are more, before the dates when there is one.
            val flags = data.trip.stops.map { it.flag }.distinct()
            val countriesLabel = Lang.text(R.string.summary_fact_countries)
            val flagsInFacts = flags.size > 1 && data.facts.any { it.second == countriesLabel }
            Row(Modifier.padding(top = u * 0.01f, bottom = u * 0.05f * k), verticalAlignment = Alignment.CenterVertically) {
                if (flags.size == 1) FlagIcon(flags[0], u * 0.034f, Modifier.padding(end = u * 0.015f))
                Text(data.trip.dates, style = TextStyle(fontFamily = Inter, fontWeight = FontWeight(500), fontSize = (u * 0.034f).sp(), color = Color.White.copy(alpha = 0.85f)))
            }
            data.facts.chunked(2).forEach { pair ->
                Row(Modifier.fillMaxWidth().padding(bottom = u * 0.035f * k)) {
                    pair.forEach { (v, l) ->
                        Column(Modifier.weight(1f)) {
                            Row(verticalAlignment = Alignment.CenterVertically) {
                                Text(v, style = TextStyle(fontFamily = Outfit, fontWeight = FontWeight(700), fontSize = (u * 0.12f * k).sp(), lineHeight = (u * 0.12f * k).sp(), letterSpacing = (-0.03).em, color = Color.White))
                                // Stacked two high beside the number, a column more for every two countries.
                                if (flagsInFacts && l == countriesLabel) Row(Modifier.padding(start = u * 0.03f), horizontalArrangement = Arrangement.spacedBy(u * 0.012f)) {
                                    flags.take(6).chunked(2).forEach { col ->
                                        Column(verticalArrangement = Arrangement.spacedBy(u * 0.01f)) { col.forEach { FlagIcon(it, u * 0.04f * k) } }
                                    }
                                }
                            }
                            Text(l.uppercase(), style = TextStyle(fontFamily = Inter, fontWeight = FontWeight(650), fontSize = (u * 0.028f).sp(), letterSpacing = 0.08.em, color = data.accent.copy(alpha = 1f)))
                        }
                    }
                    if (pair.size == 1) Spacer(Modifier.weight(1f))
                }
            }
            // Many countries without a "landen" number: the flags still show, at the foot.
            if (flags.size > 1 && !flagsInFacts) Row(horizontalArrangement = Arrangement.spacedBy(u * 0.025f)) {
                flags.forEach { FlagIcon(it, u * 0.055f) }
            }
        }
    }
}

/**
 * The name a new summary gets, as on the web: the trip and the days it covers, "Georgie 2026 · 4 t/m 7 dec". Longer than a
 * summary's name may be, it is only the days (or, for the whole trip, the trip): the summary sits in its trip anyway.
 */
internal fun summaryName(trip: String, days: String): String {
    val both = listOf(trip, days).filter { it.isNotBlank() }.joinToString(" \u00b7 ")
    return if (both.codePointCount(0, both.length) <= NameLimit.Summary) both else days.ifBlank { trip }
}
