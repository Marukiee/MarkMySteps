package nl.markmaaktmedia.markmysteps.next

import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.CubicBezierEasing
import androidx.compose.animation.core.LinearEasing
import androidx.compose.animation.core.tween
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.navigationBars
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBars
import androidx.compose.foundation.layout.windowInsetsBottomHeight
import androidx.compose.foundation.layout.windowInsetsTopHeight
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawWithContent
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.geometry.RoundRect
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.StrokeJoin
import androidx.compose.ui.graphics.TransformOrigin
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.drawscope.clipPath
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.lerp
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.onGloballyPositioned
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.layout.positionInRoot
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.drawText
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.rememberTextMeasurer
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.em
import androidx.compose.ui.unit.sp
import kotlinx.coroutines.launch
import kotlin.math.PI
import kotlin.math.asin
import kotlin.math.atan2
import kotlin.math.ceil
import kotlin.math.cos
import kotlin.math.exp
import kotlin.math.ln
import kotlin.math.max
import kotlin.math.min
import kotlin.math.roundToInt
import kotlin.math.sin
import kotlin.math.sqrt

/*
 * How far the trip would have taken you in one straight line (Mark, December 2026): a tap on the kilometres
 * under the cover opens the tile into a globe. The trip's own route straightens out, point by point, into one
 * great circle from where it started, heading for the place furthest from there, exactly as long as the number on
 * the tile. Then that line sweeps round once, like the hand of a clock, and its tip draws the circle of every
 * place the same distance could have reached; where the line ends gets its name.
 *
 * Drawn on the app's own globe (Globe.kt), not on the map: MapLibre has no globe on Android, and a circle of
 * thousands of kilometres does not close on a flat map. Centred on the start, a great circle through it is a
 * straight line and the circle round it a true circle, so the picture reads at a glance.
 */

private const val EARTH_KM = 6371.0
private const val DEG = PI / 180.0
private val Emphasized = CubicBezierEasing(0.2f, 0f, 0f, 1f)
private val Standard = CubicBezierEasing(0.4f, 0f, 0.2f, 1f)

/** What the straight line works out to, for one trip. */
internal class ReachPlan(
    val km: Int,
    val start: LonLat,
    /** Compass direction of the line, in degrees from north. */
    val bearing: Double,
    /** The line's length as an angle on the globe, in radians. */
    val theta: Double,
    val route: List<LonLat>,
    /** For each route point, how far along the trip it lies (0 to 1): where it lands on the straight line. */
    val along: DoubleArray,
    val end: LonLat,
    val startName: String?,
    /** The city the line ends at, or null out at sea. */
    val endName: String?,
    val endCountry: String?,
    /** Out at sea: the nearest city and how far it is. */
    val nearCity: String?,
    val nearKm: Int?,
)

internal fun destination(from: LonLat, bearingDeg: Double, theta: Double): LonLat {
    val l1 = from.first * DEG
    val p1 = from.second * DEG
    val b = bearingDeg * DEG
    val p2 = asin((sin(p1) * cos(theta) + cos(p1) * sin(theta) * cos(b)).coerceIn(-1.0, 1.0))
    val l2 = l1 + atan2(sin(b) * sin(theta) * cos(p1), cos(theta) - sin(p1) * sin(p2))
    return ((l2 / DEG + 540.0) % 360.0 - 180.0) to p2 / DEG
}

internal fun bearingTo(a: LonLat, b: LonLat): Double {
    val p1 = a.second * DEG
    val p2 = b.second * DEG
    val dl = (b.first - a.first) * DEG
    return atan2(sin(dl) * cos(p2), cos(p1) * sin(p2) - sin(p1) * cos(p2) * cos(dl)) / DEG
}

private fun unit(p: LonLat): DoubleArray {
    val l = p.first * DEG
    val f = p.second * DEG
    return doubleArrayOf(cos(f) * cos(l), cos(f) * sin(l), sin(f))
}

private fun lonLatOf(v: DoubleArray): LonLat = atan2(v[1], v[0]) / DEG to atan2(v[2], sqrt(v[0] * v[0] + v[1] * v[1])) / DEG

/** The point [t] of the way from [a] to [b] along the globe. */
private fun slerp(a: DoubleArray, b: DoubleArray, t: Double): DoubleArray {
    val dot = (a[0] * b[0] + a[1] * b[1] + a[2] * b[2]).coerceIn(-1.0, 1.0)
    val w = kotlin.math.acos(dot)
    if (w < 1e-9) return a
    val s = sin(w)
    if (s < 1e-6) {
        // Almost opposite: go straight through, then push back out to the surface.
        val x = a[0] + (b[0] - a[0]) * t; val y = a[1] + (b[1] - a[1]) * t; val z = a[2] + (b[2] - a[2]) * t
        val n = max(1e-9, sqrt(x * x + y * y + z * z))
        return doubleArrayOf(x / n, y / n, z / n)
    }
    val k1 = sin((1 - t) * w) / s
    val k2 = sin(t * w) / s
    return doubleArrayOf(k1 * a[0] + k2 * b[0], k1 * a[1] + k2 * b[1], k1 * a[2] + k2 * b[2])
}

private fun countryOf(code: String): String = java.util.Locale("", code.uppercase()).getDisplayCountry(Lang.locale).ifBlank { code.uppercase() }

/** The plan for [trip], or null when it has no kilometres or no route to start from. */
internal fun reachPlan(trip: Trip): ReachPlan? {
    val km = trip.km?.takeIf { it > 0 } ?: return null
    val raw = trip.segments.flatten().ifEmpty { trip.route }.ifEmpty { trip.stopDots }
    if (raw.isEmpty()) return null
    // A few hundred points are plenty for a line on a globe this size.
    val step = max(1, raw.size / 320)
    val route = raw.filterIndexed { i, _ -> i % step == 0 || i == raw.lastIndex }
    val start = route.first()
    val far = route.maxBy { angle(start, it) }
    val bearing = if (angle(start, far) < 0.01) 90.0 else bearingTo(start, far)
    val cum = DoubleArray(route.size)
    for (i in 1 until route.size) cum[i] = cum[i - 1] + angle(route[i - 1], route[i])
    val total = cum.last()
    val along = DoubleArray(route.size) { i -> if (total > 0) cum[i] / total else i.toDouble() / max(1, route.lastIndex) }
    val theta = km / EARTH_KM
    val end = destination(start, bearing, theta)
    val startNear = Airports.nearest(start.first, start.second)?.takeIf { it.second < 120 }?.first
    val endNear = Airports.nearest(end.first, end.second)
    val onLand = endNear != null && endNear.second < 160
    // Out at sea, the nearest big airport names a place people know (a small one gave "Cat Hill").
    val seaNear = if (onLand) null else Airports.nearest(end.first, end.second, "L")
    return ReachPlan(
        km, start, bearing, theta, route, along, end,
        startName = startNear?.city,
        endName = if (onLand) endNear?.first?.city else null,
        endCountry = if (onLand) endNear?.first?.country?.let(::countryOf) else null,
        nearCity = seaNear?.first?.city,
        nearKm = seaNear?.second?.let { (it / 10).roundToInt() * 10 },
    )
}

/**
 * The kilometre tile opened up: [from] is the tile on screen (in root coordinates), [tile] and [ink] its colours,
 * [value] the number it shows. The tile grows into the page and its number into the headline; Back folds it back.
 */
@Composable
internal fun ReachView(trip: Trip, plan: ReachPlan, from: Rect, tile: Color, ink: Color, value: String, dark: Boolean, onClose: () -> Unit) {
    val cs = MaterialTheme.colorScheme
    val density = LocalDensity.current
    val d = density.density
    val scope = rememberCoroutineScope()
    val open = remember { Animatable(0f) }
    val story = remember { Animatable(0f) }
    var origin by remember { mutableStateOf(Offset.Zero) }
    var closing by remember { mutableStateOf(false) }
    LaunchedEffect(Unit) {
        open.animateTo(1f, tween(520, easing = Emphasized))
    }
    LaunchedEffect(Unit) {
        kotlinx.coroutines.delay(380)
        story.animateTo(3f, tween(4600, easing = LinearEasing))
    }
    fun close() {
        if (closing) return
        closing = true
        scope.launch {
            open.animateTo(0f, tween(420, easing = Emphasized))
            onClose()
        }
    }
    androidx.activity.compose.BackHandler(onBack = ::close)

    val page = cs.background
    val e = open.value
    // Everything new on the page comes in once the tile is mostly open, and goes first when it folds back.
    val reveal = ((e - 0.45f) / 0.45f).coerceIn(0f, 1f)
    var numberH by remember { mutableFloatStateOf(0f) }
    val top = with(density) { WindowInsets.statusBars.getTop(this).toFloat() }
    val headX = 24f * d
    val headY = top + 70f * d

    Box(
        Modifier.fillMaxSize()
            .onGloballyPositioned { origin = it.positionInRoot() }
            .pointerInput(Unit) { detectTapGestures { } }
            .drawWithContent {
                val tileRect = from.translate(-origin.x, -origin.y)
                val r = Rect(
                    androidx.compose.ui.util.lerp(tileRect.left, 0f, e), androidx.compose.ui.util.lerp(tileRect.top, 0f, e),
                    androidx.compose.ui.util.lerp(tileRect.right, size.width, e), androidx.compose.ui.util.lerp(tileRect.bottom, size.height, e),
                )
                val corner = androidx.compose.ui.util.lerp(24f * d, 0f, e)
                val shape = Path().apply { addRoundRect(RoundRect(r, CornerRadius(corner))) }
                clipPath(shape) {
                    drawRect(lerp(tile, page, e))
                    this@drawWithContent.drawContent()
                }
            },
    ) {
        Column(Modifier.fillMaxSize().graphicsLayer { alpha = reveal }) {
            Spacer(Modifier.windowInsetsTopHeight(WindowInsets.statusBars))
            Row(Modifier.padding(start = 16.dp, top = 8.dp)) {
                Box(
                    Modifier.size(48.dp).clip(CircleShape).background(cs.surfaceContainerHigh).pointerInput(Unit) { detectTapGestures { close() } },
                    contentAlignment = Alignment.Center,
                ) { LineIcon(listOf(P("M19 12H5"), P("m12 19-7-7 7-7")), cs.onSurface, size = 22.dp, stroke = 2.2f) }
            }
            // Room for the number and its two lines, drawn below on their own so they can grow out of the tile.
            Spacer(Modifier.height(118.dp))
            ReachGlobe(trip, plan, dark, story.value, onReplay = {
                scope.launch { story.snapTo(0f); story.animateTo(3f, tween(4600, easing = LinearEasing)) }
            })
            Spacer(Modifier.weight(1f))
            ReachCard(plan, story.value)
            Spacer(Modifier.windowInsetsBottomHeight(WindowInsets.navigationBars))
            Spacer(Modifier.height(16.dp))
        }
        // The tile's own number grows into the headline, its label into the line under it.
        val tileRect = from.translate(-origin.x, -origin.y)
        val numStyle = TextStyle(fontFamily = Outfit, fontWeight = FontWeight(700), fontSize = 60.sp, letterSpacing = (-0.03).em, color = lerp(ink, cs.onBackground, e))
        val small = 21f / 60f
        val nx = androidx.compose.ui.util.lerp(tileRect.left + 12f * d, headX, e)
        val ny = androidx.compose.ui.util.lerp(tileRect.top + 12f * d, headY, e)
        val ns = androidx.compose.ui.util.lerp(small, 1f, e)
        Text(
            value, maxLines = 1, style = numStyle,
            modifier = Modifier.onSizeChanged { numberH = it.height.toFloat() }.graphicsLayer {
                transformOrigin = TransformOrigin(0f, 0f)
                translationX = nx; translationY = ny; scaleX = ns; scaleY = ns
            },
        )
        val labelStyle = TextStyle(fontFamily = Inter, fontWeight = FontWeight(500), fontSize = 17.sp, color = lerp(ink.copy(alpha = 0.78f), cs.onSurfaceVariant, e))
        val ls = androidx.compose.ui.util.lerp(12f / 17f, 1f, e)
        val lx = androidx.compose.ui.util.lerp(tileRect.left + 12f * d, headX + 2f * d, e)
        val ly = androidx.compose.ui.util.lerp(tileRect.top + 12f * d + numberH * small, headY + numberH - 6f * d, e)
        Text(
            Lang.text(R.string.summary_fact_km), maxLines = 1, style = labelStyle,
            modifier = Modifier.graphicsLayer {
                transformOrigin = TransformOrigin(0f, 0f)
                translationX = lx; translationY = ly; scaleX = ls; scaleY = ls
            },
        )
        val from = plan.startName?.let { "in één rechte lijn, vanaf $it" } ?: "in één rechte lijn"
        Text(
            from, maxLines = 1, style = labelStyle.copy(color = cs.onSurfaceVariant),
            modifier = Modifier.graphicsLayer {
                translationX = headX + 2f * d; translationY = headY + numberH + 18f * d; alpha = reveal
            },
        )
    }
}

@Composable
private fun ReachGlobe(trip: Trip, plan: ReachPlan, dark: Boolean, p: Float, onReplay: () -> Unit) {
    val context = LocalContext.current
    val density = LocalDensity.current.density
    val rings = remember { land(context, "land50.json") }
    val pens = remember(density) { Pens(density, 3f) }
    val proj = remember { Ortho() }
    val measurer = rememberTextMeasurer()
    val style = GlobeStyle(
        sphere = if (dark) Color(0xFF101418) else Color(0xFFEADFCE),
        land = if (dark) Color(0xFF29313A) else Color(0xFFD8C9AD),
        dark = dark,
    )
    val line = legibleColor(trip.color, dark)
    val ring = if (dark) Color(0xFF101418) else Color.White
    val labelInk = if (dark) Color(0xFFF2EDE4) else Color(0xFF1E2A33)
    val labelBg = if (dark) Color(0xFF1E262E) else Color(0xFFFFFBF5)

    // Where each route point starts and where it lands on the straight line, worked out once.
    val geo = remember(plan) {
        val from = plan.route.map(::unit)
        val to = plan.along.map { unit(destination(plan.start, plan.bearing, it * plan.theta)) }
        // Before: the middle of the route, close enough that it fills most of the globe.
        val mid = from.fold(DoubleArray(3)) { acc, v -> acc[0] += v[0]; acc[1] += v[1]; acc[2] += v[2]; acc }
            .let { v -> val n = max(1e-9, sqrt(v[0] * v[0] + v[1] * v[1] + v[2] * v[2])); doubleArrayOf(v[0] / n, v[1] / n, v[2] / n) }
        val midLL = lonLatOf(mid)
        val spread = plan.route.maxOf { angle(midLL, it) }.coerceAtLeast(0.4) * DEG
        val zoomA = (0.8 / sin(spread)).coerceIn(1.0, 40.0)
        // After: centred on the start, so the line runs straight out and the circle is round. A line too long for
        // the near side moves the centre along it, so where it ends still shows.
        val turn = (plan.theta - 78 * DEG).coerceAtLeast(0.0)
        val centreB = if (turn > 0) unit(destination(plan.start, plan.bearing, turn)) else unit(plan.start)
        val zoomB = if (plan.theta <= 78 * DEG) (0.86 / sin(plan.theta)).coerceIn(1.0, 40.0) else 1.0
        arrayOf(from, to, listOf(mid, centreB), listOf(doubleArrayOf(zoomA, zoomB)))
    }
    @Suppress("UNCHECKED_CAST") val from = geo[0] as List<DoubleArray>
    @Suppress("UNCHECKED_CAST") val to = geo[1] as List<DoubleArray>
    @Suppress("UNCHECKED_CAST") val centres = geo[2] as List<DoubleArray>
    @Suppress("UNCHECKED_CAST") val zooms = (geo[3] as List<DoubleArray>)[0]

    fun phase(start: Float, length: Float) = Standard.transform(((p - start) / length).coerceIn(0f, 1f))
    val straighten = phase(0.2f, 1.0f)
    val camera = phase(0.55f, 1.0f)
    val sweep = phase(1.35f, 1.2f)
    val pop = ((p - 2.5f) / 0.35f).coerceIn(0f, 1f)

    Canvas(
        Modifier.fillMaxWidth().aspectRatio(1f).padding(horizontal = 12.dp)
            .pointerInput(Unit) { detectTapGestures { onReplay() } },
    ) {
        val d = density
        val base = size.minDimension / 2f - 4f * d
        val zoom = exp(ln(zooms[0]) + (ln(zooms[1]) - ln(zooms[0])) * camera).toFloat()
        val c = lonLatOf(slerp(centres[0], centres[1], camera.toDouble()))
        val cx = size.width / 2f
        val cy = size.height / 2f
        proj.set(c.first, c.second, cx, cy, base * zoom)
        val disc = Path().apply { addOval(Rect(Offset(cx, cy), base)) }
        clipPath(disc) {
            drawCircle(style.sphere, base * zoom, Offset(cx, cy))
            drawLand(rings, proj, style.land, pens)

            // The circle: a wedge that fills as the hand goes round, and the rim its tip draws.
            val bearingNow = plan.bearing + 360.0 * sweep
            if (sweep > 0f) {
                val steps = max(2, ceil(240 * sweep).toInt())
                val rim = Path()
                val wedge = Path()
                proj.project(plan.start.first, plan.start.second)
                wedge.moveTo(proj.px, proj.py)
                for (k in 0..steps) {
                    val b = plan.bearing + 360.0 * sweep * k / steps
                    val q = destination(plan.start, b, plan.theta)
                    val near = proj.project(q.first, q.second)
                    if (k == 0) rim.moveTo(proj.px, proj.py) else rim.lineTo(proj.px, proj.py)
                    wedge.lineTo(proj.px, proj.py)
                    if (!near) continue
                }
                wedge.close()
                drawPath(wedge, line.copy(alpha = 0.10f + 0.06f * sweep))
                drawPath(rim, line.copy(alpha = 0.9f), style = Stroke(2.2f * d, cap = StrokeCap.Round, join = StrokeJoin.Round))
            }

            // The line: the route straightening, then the same line as the hand going round.
            val path = Path()
            var pen = false
            if (sweep <= 0f) {
                for (i in from.indices) {
                    val v = slerp(from[i], to[i], straighten.toDouble())
                    val q = lonLatOf(v)
                    val near = proj.project(q.first, q.second)
                    if (!near) { pen = false; continue }
                    if (!pen) { path.moveTo(proj.px, proj.py); pen = true } else path.lineTo(proj.px, proj.py)
                }
            } else {
                for (k in 0..64) {
                    val q = destination(plan.start, bearingNow, plan.theta * k / 64)
                    val near = proj.project(q.first, q.second)
                    if (!near) { pen = false; continue }
                    if (!pen) { path.moveTo(proj.px, proj.py); pen = true } else path.lineTo(proj.px, proj.py)
                }
            }
            drawPath(path, line, style = Stroke(3.2f * d, cap = StrokeCap.Round, join = StrokeJoin.Round))

            // Where it started, and where the line ends once the hand is back.
            if (proj.project(plan.start.first, plan.start.second)) {
                drawCircle(ring, 6.5f * d, Offset(proj.px, proj.py))
                drawCircle(line, 4.5f * d, Offset(proj.px, proj.py))
            }
            if (pop > 0f && proj.project(plan.end.first, plan.end.second)) {
                val grow = popOut(pop)
                val at = Offset(proj.px, proj.py)
                drawCircle(line.copy(alpha = 0.22f * (1f - pop)), (8f + 18f * pop) * d, at)
                drawCircle(ring, 8f * d * grow, at)
                drawCircle(line, 6f * d * grow, at)
                val name = plan.endName ?: "op zee"
                val text = measurer.measure(name, TextStyle(fontFamily = Outfit, fontWeight = FontWeight(650), fontSize = 14.sp, color = labelInk))
                val w = text.size.width + 20f * d
                val h = text.size.height + 10f * d
                // The label goes on the side away from the start, so it never sits on the line.
                // Toward the middle of the globe, so it never runs off its edge.
                val right = at.x < cx
                val lx = if (right) at.x + 12f * d else at.x - 12f * d - w
                val ly = at.y - h / 2f
                val a = pop
                drawRoundRect(labelBg.copy(alpha = a), Offset(lx, ly), Size(w, h), CornerRadius(h / 2f))
                drawText(text, topLeft = Offset(lx + 10f * d, ly + 5f * d), alpha = a)
            }
        }
        drawCircle(line.copy(alpha = 0.18f), base, Offset(cx, cy), style = Stroke(1.2f * d))
    }
}

/** 0 to 1 with a little overshoot, for something that pops into place. */
private fun popOut(t: Float): Float {
    val c = 1.7f
    val x = t - 1f
    return 1f + (c + 1f) * x * x * x + c * x * x
}

@Composable
private fun ReachCard(plan: ReachPlan, p: Float) {
    val cs = MaterialTheme.colorScheme
    val show = ((p - 2.55f) / 0.45f).coerceIn(0f, 1f)
    val earth = plan.km / 40075.0
    val share = if (earth >= 1.0) "%.1f keer rond de aarde".format(Lang.locale, earth) else "${(earth * 100).roundToInt()}% van de omtrek van de aarde"
    Column(
        Modifier.padding(horizontal = 16.dp).fillMaxWidth()
            .graphicsLayer { alpha = show; translationY = (1f - show) * 24f * density }
            .clip(RoundedCornerShape(26.dp)).background(cs.surfaceContainer).padding(horizontal = 20.dp, vertical = 18.dp),
    ) {
        Text(
            plan.endName?.let { "Tot $it" } ?: "Midden op zee",
            style = TextStyle(fontFamily = Fraunces, fontWeight = FontWeight(600), fontSize = 30.sp, color = cs.onSurface),
        )
        val second = plan.endCountry ?: plan.nearCity?.let { c -> "Zo'n ${"%,d".format(Lang.locale, plan.nearKm ?: 0)} km van $c" }
        if (second != null) Text(second, style = TextStyle(fontFamily = Inter, fontWeight = FontWeight(500), fontSize = 15.sp, color = cs.onSurfaceVariant))
        Spacer(Modifier.height(12.dp))
        Text(
            "De cirkel is alles wat je met dezelfde kilometers had kunnen halen. Dat is $share.",
            style = TextStyle(fontFamily = Inter, fontWeight = FontWeight(450), fontSize = 14.sp, lineHeight = 20.sp, color = cs.onSurfaceVariant),
        )
    }
}
