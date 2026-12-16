package nl.markmaaktmedia.markmysteps.next

import android.content.Context
import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.tween
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.foundation.gestures.detectDragGestures
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.MutableLongState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.runtime.snapshotFlow
import androidx.compose.runtime.withFrameNanos
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.shadow
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.PathEffect
import androidx.compose.ui.graphics.PathFillType
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.StrokeJoin
import androidx.compose.ui.graphics.TransformOrigin
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.drawscope.clipRect
import androidx.compose.ui.graphics.drawscope.rotateRad
import androidx.compose.ui.graphics.drawscope.scale
import androidx.compose.ui.graphics.drawscope.translate
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.input.pointer.util.VelocityTracker
import androidx.compose.ui.layout.boundsInWindow
import androidx.compose.ui.layout.layout
import androidx.compose.ui.layout.onGloballyPositioned
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Constraints
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.isActive
import org.json.JSONArray
import kotlin.math.PI
import kotlin.math.abs
import kotlin.math.acos
import kotlin.math.asin
import kotlin.math.atan2
import kotlin.math.cos
import kotlin.math.floor
import kotlin.math.hypot
import kotlin.math.max
import kotlin.math.min
import kotlin.math.pow
import kotlin.math.roundToInt
import kotlin.math.sin
import kotlin.math.sqrt

/*
 * The home page globe, after GlobeBackdrop.tsx: the same land (Natural Earth),
 * the same orthographic projection centred on latitude 38, the same colours,
 * line widths and dashes, and the same rules for what gets a dot:
 *
 *  - a dot only where a recorded route starts or ends, and at the far end of a
 *    flight (never at the home airport), an airport snapped onto the trip's own
 *    stop when that is within about 55 km;
 *  - places within about 13 km are one dot, shared by every trip that ends or
 *    passes there;
 *  - a finished trip's dot is solid with a light rim, an upcoming trip's dot has
 *    a white ring and its route is dotted;
 *  - a jump of more than 6 degrees that one of the trip's flights covers is a
 *    grey dashed bow, as is any jump of more than 16 degrees;
 *  - an airport with no dot of its own nearby gets a small grey point;
 *  - colours are made legible on the globe: darker on the light one, lighter on
 *    the dark one.
 *
 * The stops in between only get dots when a trip is open (the trip page), or
 * on the touring home globe for the trip on show.
 *
 * All of that is geography, so it is worked out once per list of trips
 * (GlobeScene); a frame only projects and paints. The motion of the touring
 * globe lives in GlobeTour.kt.
 */

/** A land ring with the cap around it, so rings on the far side are skipped unprojected. */
internal class LandRing(val pts: DoubleArray, val vx: Double, val vy: Double, val vz: Double, val minDot: Double, val reach: Double, val xyz: FloatArray)

private val landCache = HashMap<String, List<LandRing>>()

// Read from a background thread too (the fine coast of a close look), so one at a time.
internal fun land(context: Context, file: String): List<LandRing> = synchronized(landCache) { landCache.getOrPut(file) {
    val text = context.assets.open(file).bufferedReader().use { it.readText() }
    val rings = JSONArray(text)
    List(rings.length()) { i -> landRing(rings.getJSONArray(i)) }
} }

/**
 * Every country as its own rings (countries110.json), for a map that shows the
 * borders: filled like the land, outlined with a hairline, coast and borders
 * from the same set so they meet.
 */
private fun countryRings(context: Context): List<LandRing> = landCache.getOrPut("countries110.json") {
    val all = JSONArray(context.assets.open("countries110.json").bufferedReader().use { it.readText() })
    buildList {
        for (c in 0 until all.length()) {
            val polys = all.getJSONObject(c).getJSONArray("p")
            for (p in 0 until polys.length()) {
                val poly = polys.getJSONArray(p)
                for (r in 0 until poly.length()) add(landRing(poly.getJSONArray(r)))
            }
        }
    }
}

private fun landRing(ring: JSONArray): LandRing {
    val flat = DoubleArray(ring.length() * 2)
    var x = 0.0
    var y = 0.0
    var z = 0.0
    for (j in 0 until ring.length()) {
        val p = ring.getJSONArray(j)
        flat[j * 2] = p.getDouble(0)
        flat[j * 2 + 1] = p.getDouble(1)
        val la = flat[j * 2 + 1] * RAD
        val lo = flat[j * 2] * RAD
        x += cos(la) * cos(lo)
        y += cos(la) * sin(lo)
        z += sin(la)
    }
    val len = sqrt(x * x + y * y + z * z).takeIf { it > 0 } ?: 1.0
    x /= len
    y /= len
    z /= len
    var reach = 0.0
    for (j in 0 until ring.length()) {
        val la = flat[j * 2 + 1] * RAD
        val lo = flat[j * 2] * RAD
        val d = cos(la) * cos(lo) * x + cos(la) * sin(lo) * y + sin(la) * z
        reach = max(reach, acos(d.coerceIn(-1.0, 1.0)))
    }
    // Visible when some of it is within 90 degrees of the centre, two spare.
    // Every point as a unit vector, so a frame projects it with a few multiplications instead of sines.
    val xyz = FloatArray(ring.length() * 3)
    for (j in 0 until ring.length()) {
        val la = flat[j * 2 + 1] * RAD
        val lo = flat[j * 2] * RAD
        xyz[j * 3] = (cos(la) * cos(lo)).toFloat()
        xyz[j * 3 + 1] = (cos(la) * sin(lo)).toFloat()
        xyz[j * 3 + 2] = sin(la).toFloat()
    }
    return LandRing(flat, x, y, z, -sin(reach + 0.035), reach, xyz)
}

private const val RAD = PI / 180.0
private const val FLIGHT_DEG = 6.0
private const val INTERCONTINENTAL_DEG = 16.0
private const val SAME_PLACE_DEG = 0.12
private const val AIRPORT_OF_CITY_DEG = 0.5
private const val HOME_AIRPORT_DEG = 0.4

/** Orthographic projection, reused every frame: results land in [px], [py]. */
internal class Ortho {
    var lon0 = 0.0
        private set
    var lat0 = 0.0
        private set
    var cx = 0f
        private set
    var cy = 0f
        private set
    var r = 0f
        private set
    private var sinLat0 = 0.0
    private var cosLat0 = 1.0
    private var sinLon0 = 0.0
    private var cosLon0 = 1.0
    var px = 0f
        private set
    var py = 0f
        private set

    fun set(lon0: Double, lat0: Double, cx: Float, cy: Float, r: Float) {
        this.lon0 = lon0
        this.lat0 = lat0
        this.cx = cx
        this.cy = cy
        this.r = r
        sinLat0 = sin(lat0 * RAD)
        cosLat0 = cos(lat0 * RAD)
        sinLon0 = sin(lon0 * RAD)
        cosLon0 = cos(lon0 * RAD)
    }

    /** [project] for a point given as a unit vector: the same result, without trigonometry. */
    fun projectUnit(ux: Float, uy: Float, uz: Float): Boolean {
        val x = uy * cosLon0 - ux * sinLon0
        val c = ux * cosLon0 + uy * sinLon0
        val y = cosLat0 * uz - sinLat0 * c
        if (sinLat0 * uz + cosLat0 * c >= 0) {
            px = cx + (x * r).toFloat()
            py = cy - (y * r).toFloat()
            return true
        }
        val len = max(1e-9, hypot(x, y))
        px = cx + (x / len * r).toFloat()
        py = cy - (y / len * r).toFloat()
        return false
    }

    /** True on the near side; a far point is put on the rim, which closes land shapes there. */
    fun project(lon: Double, lat: Double, lift: Double = 0.0): Boolean {
        val l = (lon - lon0) * RAD
        val p = lat * RAD
        val cosP = cos(p)
        val x = cosP * sin(l)
        val y = cosLat0 * sin(p) - sinLat0 * cosP * cos(l)
        val near = sinLat0 * sin(p) + cosLat0 * cosP * cos(l)
        if (near >= 0) {
            val k = 1 + lift
            px = cx + (x * r * k).toFloat()
            py = cy - (y * r * k).toFloat()
            return true
        }
        val len = max(1e-9, hypot(x, y))
        px = cx + (x / len * r).toFloat()
        py = cy - (y / len * r).toFloat()
        return false
    }

    /** [project] for a point of a flight bow, with px, py where it really is; how much of it shows ([bowShow]). */
    fun projectSeen(lon: Double, lat: Double, lift: Double): Float {
        val l = (lon - lon0) * RAD
        val p = lat * RAD
        val cosP = cos(p)
        val x = cosP * sin(l)
        val y = cosLat0 * sin(p) - sinLat0 * cosP * cos(l)
        val near = sinLat0 * sin(p) + cosLat0 * cosP * cos(l)
        val k = 1 + lift
        px = cx + (x * r * k).toFloat()
        py = cy - (y * r * k).toFloat()
        return bowShow(near, k).toFloat()
    }

    /**
     * Where the line from unit point [a] to [b] (indices into [xyz], one near and one far) crosses the horizon, as an
     * angle around the rim (counterclockwise from the right, as the screen shows it).
     */
    fun horizonAngle(xyz: FloatArray, a: Int, b: Int): Double {
        val ax = xyz[a * 3].toDouble(); val ay = xyz[a * 3 + 1].toDouble(); val az = xyz[a * 3 + 2].toDouble()
        val bx = xyz[b * 3].toDouble(); val by = xyz[b * 3 + 1].toDouble(); val bz = xyz[b * 3 + 2].toDouble()
        val da = sinLat0 * az + cosLat0 * (ax * cosLon0 + ay * sinLon0)
        val db = sinLat0 * bz + cosLat0 * (bx * cosLon0 + by * sinLon0)
        val t = if (da != db) (da / (da - db)).coerceIn(0.0, 1.0) else 0.5
        val ux = ax + (bx - ax) * t
        val uy = ay + (by - ay) * t
        val uz = az + (bz - az) * t
        val c = ux * cosLon0 + uy * sinLon0
        return atan2(cosLat0 * uz - sinLat0 * c, uy * cosLon0 - ux * sinLon0)
    }

    /** Dot of the view centre with a unit vector: above minus sin(reach) it can show. */
    fun facing(vx: Double, vy: Double, vz: Double): Double {
        val lo = lon0 * RAD
        return cosLat0 * cos(lo) * vx + cosLat0 * sin(lo) * vy + sinLat0 * vz
    }

    /** The place under a screen point, or null off the disc. */
    fun invert(x: Float, y: Float): LonLat? {
        val sx = ((x - cx) / r).toDouble()
        val sy = ((cy - y) / r).toDouble()
        val rho = hypot(sx, sy)
        if (rho > 1) return null
        if (rho < 1e-9) return lon0 to lat0
        val c = asin(rho)
        val lat = asin((cos(c) * sinLat0 + sy * sin(c) * cosLat0 / rho).coerceIn(-1.0, 1.0))
        val lon = lon0 + atan2(sx * sin(c), rho * cos(c) * cosLat0 - sy * sin(c) * sinLat0) / RAD
        return ((lon + 540) % 360 - 180) to lat / RAD
    }
}

fun angle(a: LonLat, b: LonLat): Double {
    val (l1, p1) = a.first * RAD to a.second * RAD
    val (l2, p2) = b.first * RAD to b.second * RAD
    val d = sin(p1) * sin(p2) + cos(p1) * cos(p2) * cos(l2 - l1)
    return acos(d.coerceIn(-1.0, 1.0)) / RAD
}

private fun greatCircle(a: LonLat, b: LonLat, steps: Int): List<LonLat> {
    val (l1, p1) = a.first * RAD to a.second * RAD
    val (l2, p2) = b.first * RAD to b.second * RAD
    val v1 = doubleArrayOf(cos(p1) * cos(l1), cos(p1) * sin(l1), sin(p1))
    val v2 = doubleArrayOf(cos(p2) * cos(l2), cos(p2) * sin(l2), sin(p2))
    val omega = acos((v1[0] * v2[0] + v1[1] * v2[1] + v1[2] * v2[2]).coerceIn(-1.0, 1.0))
    if (omega < 1e-6) return listOf(a, b)
    return (0..steps).map { i ->
        val t = i.toDouble() / steps
        val s1 = sin((1 - t) * omega) / sin(omega)
        val s2 = sin(t * omega) / sin(omega)
        val x = s1 * v1[0] + s2 * v2[0]
        val y = s1 * v1[1] + s2 * v2[1]
        val z = s1 * v1[2] + s2 * v2[2]
        atan2(y, x) / RAD to atan2(z, sqrt(x * x + y * y)) / RAD
    }
}

/** How high a flight's bow is [t] along it: an orthographic point at height R sits R times as far out. */
private fun bowLift(span: Double, t: Double): Double = min(0.22, span / 180.0 * 0.9) * sin(PI * t)

// --- Colour helpers, ported from GlobeBackdrop.tsx ---

private fun rgbToHsl(c: Color): FloatArray {
    val r = c.red
    val g = c.green
    val b = c.blue
    val mx = maxOf(r, g, b)
    val mn = minOf(r, g, b)
    val l = (mx + mn) / 2
    var h = 0f
    var s = 0f
    val d = mx - mn
    if (d != 0f) {
        s = d / (1 - abs(2 * l - 1))
        h = when (mx) {
            r -> ((g - b) / d) % 6
            g -> (b - r) / d + 2
            else -> (r - g) / d + 4
        } * 60
        if (h < 0) h += 360
    }
    return floatArrayOf(h, s * 100, l * 100)
}

/** legibleColor(): nudged into a readable range on the light or dark globe. */
fun legibleColor(c: Color, dark: Boolean): Color {
    val (h, s, l) = rgbToHsl(c).let { Triple(it[0], it[1], it[2]) }
    val s2 = min(96f, max(s, 48f))
    val l2 = if (dark) min(80f, max(l, 50f)) else max(26f, min(l, 54f))
    return Color.hsl(h, s2 / 100f, l2 / 100f)
}

/** recede(): a trip stepping back behind the one on show loses colour, not opacity. */
private fun recede(c: Color, dark: Boolean, f: Float): Color {
    if (f <= 0.001f) return c
    val hsl = rgbToHsl(c)
    val target = if (dark) 46f else 58f
    val s = hsl[1] * (1 - 0.72f * f)
    val l = hsl[2] + (target - hsl[2]) * 0.6f * f
    return Color.hsl(hsl[0], (s / 100f).coerceIn(0f, 1f), (l / 100f).coerceIn(0f, 1f), c.alpha)
}

data class GlobeStyle(
    val sphere: Color,
    val land: Color,
    val dark: Boolean,
    /** Route width in dp (1.9 on the web). */
    val routeWidth: Float = 1.9f,
    /** Country borders as hairlines in this colour (a map that says where you are), or none. */
    val borders: Color? = null,
    /** The flights as grey dashed bows with their airports; a poster of the route itself leaves them out. */
    val flights: Boolean = true,
)

private data class Place(val at: LonLat, val members: MutableList<Trip>)

/**
 * Where a trip's stops are on the globe: its named stops, or for a trip from the server (which sends only the
 * points) its stop points, as on the web. Without them an airport was never snapped onto its city, so Istanbul had
 * a dot at the airport beside the one in town, and a picked trip's stops never came out.
 */
internal val Trip.stopDots: List<LonLat> get() = stops.map { it.at }.ifEmpty { stopPoints }

/** One unbroken run of a trip's route, sampled along great circles as lon, lat pairs. */
private class SceneRun(val trip: Trip, val pts: DoubleArray)

/** One flight bow, with the lift at each sample and every trip that flew it. */
private class SceneBow(val pts: DoubleArray, val lift: DoubleArray, val tripIds: List<String>)

/** Everything about the trips that does not depend on where the globe is looking. */
private class GlobeScene(
    val trips: List<Trip>,
    val colors: Map<String, Color>,
    val runs: List<SceneRun>,
    val bows: List<SceneBow>,
    val airports: DoubleArray,
    val places: List<Place>,
    /** Where a trip's name card sits: its start, snapped to a dot of its own. */
    val labelAt: Map<String, LonLat>,
    /** Stops without a full dot on top of them, for the trip on show. */
    val freeStops: Map<String, List<LonLat>>,
)

private fun flatten(points: List<LonLat>) = DoubleArray(points.size * 2).also { out ->
    points.forEachIndexed { i, p ->
        out[i * 2] = p.first
        out[i * 2 + 1] = p.second
    }
}

private fun buildScene(trips: List<Trip>, dark: Boolean): GlobeScene {
    val colors = trips.associate { it.id to legibleColor(it.color, dark) }
    val runs = mutableListOf<SceneRun>()
    val bows = mutableListOf<Triple<LonLat, LonLat, String>>()
    val airports = mutableListOf<LonLat>()

    // --- Routes, split where a jump is a flight ---
    for (trip in trips) {
        val run = mutableListOf<LonLat>()
        fun flush() {
            if (run.size >= 2) {
                val samples = run.zipWithNext().flatMap { (a, b) -> greatCircle(a, b, max(2, (angle(a, b) / 1.5).toInt())) }
                runs += SceneRun(trip, flatten(samples))
            }
            run.clear()
        }
        // Each recorded piece on its own (Trip.segments): joined end to start they drew a straight line
        // between two pieces, such as from Marrakesh to Rabat beside the train ride that was recorded.
        for (piece in trip.segments.ifEmpty { listOf(trip.route) }) {
            piece.forEachIndexed { i, b ->
                if (i == 0) {
                    run += b
                    return@forEachIndexed
                }
                val a = piece[i - 1]
                val gap = angle(a, b)
                val flown = trip.flights.any { (s, e) ->
                    (angle(s, a) < 1.2 && angle(e, b) < 1.2) || (angle(s, b) < 1.2 && angle(e, a) < 1.2)
                }
                when {
                    gap > FLIGHT_DEG && flown -> { flush(); run += b }
                    gap > INTERCONTINENTAL_DEG -> { flush(); bows += Triple(a, b, trip.id); airports += a; airports += b; run += b }
                    else -> run += b
                }
            }
            flush()
        }
        // The same legs the plane flies (with a layover as its own hop), so it always flies over its line.
        val hops = trip.flightLegs.flatMap { it.zipWithNext() }.ifEmpty { trip.flights }
        for (f in hops) {
            bows += Triple(f.first, f.second, trip.id)
            airports += f.first
            airports += f.second
        }
    }

    // --- Flights: grey dashed bows, one per route however many trips flew it ---
    val bowKeys = LinkedHashMap<String, Pair<Triple<LonLat, LonLat, String>, MutableList<String>>>()
    for (bow in bows) {
        val (a, b, id) = bow
        val key = listOf(a, b).map { "${(it.first / 1.2).roundToInt()},${(it.second / 1.2).roundToInt()}" }.sorted().joinToString("|")
        val held = bowKeys.getOrPut(key) { bow to mutableListOf() }
        if (id !in held.second) held.second += id
    }
    val sceneBows = bowKeys.values.map { (bow, ids) ->
        val (a, b) = bow
        val span = angle(a, b)
        val pts = greatCircle(a, b, max(12, (span / 1.2).toInt()))
        SceneBow(flatten(pts), DoubleArray(pts.size) { i -> bowLift(span, i.toDouble() / (pts.size - 1)) }, ids)
    }

    // --- Places with a dot: route ends and far flight ends, snapped and merged ---
    val places = mutableListOf<Place>()
    fun addEndpoint(p: LonLat, trip: Trip) {
        val g = places.firstOrNull { angle(it.at, p) < SAME_PLACE_DEG }
        if (g == null) places += Place(p, mutableListOf(trip)) else if (trip !in g.members) g.members += trip
    }
    fun snapToStop(trip: Trip, p: LonLat): LonLat =
        trip.stopDots.filter { angle(it, p) < AIRPORT_OF_CITY_DEG }.minByOrNull { angle(it, p) } ?: p
    for (trip in trips) {
        // A spot picked by hand in the trip's settings is its one dot, as on the web: snapped onto the nearest
        // point of the recorded line, so it always sits on the route and never on empty land.
        trip.marker?.let { mk ->
            addEndpoint(trip.segments.flatten().minByOrNull { angle(it, mk) } ?: mk, trip)
            continue
        }
        val points = mutableListOf<LonLat>()
        // A track that starts or ends at one of your home airports (the phone already on at Schiphol) does
        // not make that airport a place of the trip: its dot is where the trip itself begins and ends.
        trip.route.firstOrNull { !AirportPref.isHome(it, HOME_AIRPORT_DEG) }?.let { points += it }
        trip.route.lastOrNull { !AirportPref.isHome(it, HOME_AIRPORT_DEG) }?.let { points += it }
        for ((s, e) in trip.flights) {
            if (!AirportPref.isHome(s, HOME_AIRPORT_DEG)) points += s
            if (!AirportPref.isHome(e, HOME_AIRPORT_DEG)) points += e
        }
        points.forEach { addEndpoint(snapToStop(trip, it), trip) }
    }
    // A trip passing through a place another trip ends at joins that dot.
    for (trip in trips) for (p in trip.route) {
        places.firstOrNull { angle(it.at, p) < SAME_PLACE_DEG }?.let { if (trip !in it.members) it.members += trip }
    }

    // Airports with no dot of their own nearby: a small grey point.
    val dotted = places.map { it.at } + trips.flatMap { t -> t.stopDots }
    val airportSeen = HashSet<String>()
    val shownAirports = mutableListOf<LonLat>()
    for (ap in airports) {
        val k = "${(ap.first / 1.2).roundToInt()},${(ap.second / 1.2).roundToInt()}"
        if (!airportSeen.add(k)) continue
        if (dotted.any { angle(it, ap) < AIRPORT_OF_CITY_DEG }) continue
        shownAirports += ap
    }

    val labelAt = trips.associate { trip ->
        // The name goes where the trip begins, never on the home airport the track happened to start at.
        val want = trip.marker ?: trip.segments.flatten().firstOrNull { !AirportPref.isHome(it, HOME_AIRPORT_DEG) } ?: trip.route.firstOrNull { !AirportPref.isHome(it, HOME_AIRPORT_DEG) } ?: trip.stops.firstOrNull()?.at ?: trip.route.firstOrNull() ?: HomeAirport
        trip.id to (places.filter { trip in it.members }.minByOrNull { angle(it.at, want) }?.at ?: want)
    }
    val freeStops = trips.associate { trip ->
        trip.id to trip.stopDots.filter { s -> places.none { angle(it.at, s) < SAME_PLACE_DEG } }
    }
    return GlobeScene(trips, colors, runs, sceneBows, flatten(shownAirports), places, labelAt, freeStops)
}

/** Strokes and paths made once per density, reused every frame. */
internal class Pens(d: Float, routeWidth: Float) {
    val land = Path().apply { fillType = PathFillType.EvenOdd }
    val path = Path()
    /** The dashes of a flight bow going over the horizon, sorted by how much of them shows. */
    val fading = Array(BOW_LEVELS + 1) { Path() }
    val bowFading = Stroke(width = 1.2f * d, cap = StrokeCap.Round)
    /** How much of each point of a flight bow shows. */
    var show = FloatArray(256)
    var scratch = FloatArray(4096)
    var zones = IntArray(4096)
    /** A ring's points as projected, and which of them are on the near side. */
    var raw = FloatArray(4096)
    var near = BooleanArray(2048)

    /** Puts point [m] of a land outline into [scratch], growing it when full; the next index. */
    fun put(m: Int, x: Float, y: Float): Int {
        if (scratch.size < (m + 1) * 2) scratch = scratch.copyOf(max(scratch.size * 2, (m + 1) * 2))
        scratch[m * 2] = x
        scratch[m * 2 + 1] = y
        return m + 1
    }
    val route = Stroke(width = routeWidth * d, cap = StrokeCap.Round, join = StrokeJoin.Round)
    val upcoming = Stroke(
        width = 1.8f * d, cap = StrokeCap.Round, join = StrokeJoin.Round,
        pathEffect = PathEffect.dashPathEffect(floatArrayOf(2f * d, 7f * d)),
    )
    val bow = Stroke(width = 1.2f * d, cap = StrokeCap.Round, pathEffect = PathEffect.dashPathEffect(floatArrayOf(2f * d, 5f * d)))
    val upRing = Stroke(2f * d)
    val rim = Stroke(1.2f * d)
    val stopRim = Stroke(1.1f * d)

    /** The web's airliner outline, half length 1, nose at +x. */
    val plane = Path().apply {
        val half = floatArrayOf(1f, 0f, 0.55f, 0.13f, 0.12f, 0.14f, -0.06f, 0.86f, -0.3f, 0.86f, -0.28f, 0.14f, -0.72f, 0.13f, -0.8f, 0.46f, -0.97f, 0.46f, -1f, 0.05f)
        moveTo(1f, 0f)
        for (i in half.indices step 2) lineTo(half[i], half[i + 1])
        for (i in half.size - 2 downTo 0 step 2) lineTo(half[i], -half[i + 1])
        close()
    }
}

/**
 * [zoom] 1 is the whole globe, as on the home page; the trip page zooms in on
 * a trip and shows all its stops ([showStops]), drawn from the finer land.
 *
 * With [tour] the globe behaves as on the web's home page: pinch to zoom, drag
 * to turn (with a little inertia), and when left alone it tours the trips,
 * framing one at a time while a light runs its journey. A tap on a trip frames
 * it and shows its name card; a tap on the card calls [onTripTap]. [onScale]
 * hears the zoom (1 = whole globe) whenever it changes.
 */
@Composable
fun Globe(
    trips: List<Trip>,
    style: GlobeStyle,
    modifier: Modifier = Modifier,
    centerLon: Double = 8.0,
    centerLat: Double = 38.0,
    zoom: Float = 1f,
    showStops: Boolean = false,
    turnable: Boolean = true,
    tour: Boolean = false,
    onTripTap: ((Trip) -> Unit)? = null,
    onScale: ((Float) -> Unit)? = null,
    /** Moves the globe's centre sideways, as a share of the width (room for a card beside it). */
    shiftX: Float = 0f,
    /** The same, up or down, as a share of the height. */
    shiftY: Float = 0f,
    /** Photos to show on the trip the tour frames, by trip id (the guest's home): round, where they were taken. */
    pins: Map<String, List<GlobePin>> = emptyMap(),
    /** The tour zooms in until a trip fills about half the globe, with the fine coast (the guest's home). */
    closeUp: Boolean = false,
) {
    val context = LocalContext.current
    val density = LocalDensity.current.density
    val rings = remember(zoom, style.borders != null) { if (style.borders != null) countryRings(context) else land(context, if (zoom > 2f) "land50.json" else "land110.json") }
    val scene = remember(trips, style.dark) { buildScene(trips, style.dark) }
    val pens = remember(density, style.routeWidth) { Pens(density, style.routeWidth) }
    val proj = remember { Ortho() }

    if (tour) {
        TouringGlobe(trips, scene, rings, pens, proj, style, modifier, centerLon, showStops, onTripTap, onScale, pins, closeUp)
        return
    }

    var drag by remember { mutableFloatStateOf(0f) }
    val intro = remember { Animatable(if (zoom > 1f) 0f else -28f) }
    LaunchedEffect(Unit) { intro.animateTo(0f, tween(1400)) }

    Canvas(
        if (!turnable) modifier else modifier.pointerInput(Unit) {
            detectDragGestures { change, amount ->
                change.consume()
                drag += amount.x / density * 0.35f / zoom
            }
        },
    ) {
        val inset = if (zoom > 1f) 0f else 10f * density
        val radius = (min(size.width, size.height) / 2f - 2f * density - inset) * zoom
        proj.set(centerLon - drag - intro.value, centerLat, size.width * (0.5f + shiftX), size.height * (0.5f + shiftY) + inset, radius)
        clipRect {
            drawCircle(style.sphere, radius, Offset(proj.cx, proj.cy))
            drawLand(rings, proj, style.land, pens)
            style.borders?.let { drawPath(pens.land, it, style = Stroke(0.8f * density, join = StrokeJoin.Round)) }
            drawScene(scene, proj, style, pens, showStops, null)
        }
    }
}

@Composable
private fun TouringGlobe(
    trips: List<Trip>,
    scene: GlobeScene,
    rings: List<LandRing>,
    pens: Pens,
    proj: Ortho,
    style: GlobeStyle,
    modifier: Modifier,
    centerLon: Double,
    showStops: Boolean,
    onTripTap: ((Trip) -> Unit)?,
    onScale: ((Float) -> Unit)?,
    pins: Map<String, List<GlobePin>> = emptyMap(),
    closeUp: Boolean = false,
) {
    val density = LocalDensity.current.density
    val context = LocalContext.current
    val motion = remember { GlobeMotion(centerLon) }
    motion.closeUp = closeUp
    // The fine coast for a close look, read off the main thread; the coarse one until then and when zoomed out.
    var fine by remember { mutableStateOf<List<LandRing>?>(null) }
    if (closeUp) LaunchedEffect(Unit) { fine = kotlinx.coroutines.withContext(kotlinx.coroutines.Dispatchers.Default) { land(context, "land50.json") } }
    val currentPins by rememberUpdatedState(pins)
    val pinFrame = remember { PinFrame() }
    val cardRect = remember { FloatArray(4) }
    // How wide the name card may be beside its dot, in steps of 8 dp: set by the frame loop only when it changes, so
    // the card is measured again as the camera moves its dot, not every frame.
    val cardRoom = remember { androidx.compose.runtime.mutableFloatStateOf(0f) }
    // Trips the tour can frame: anything with a place on the map, biggest first.
    val tourTrips = remember(trips) { trips.filter { it.route.isNotEmpty() || it.stops.isNotEmpty() }.map(::TourTrip).sortedByDescending { it.size } }
    val currentTrips by rememberUpdatedState(tourTrips)
    // Test mode only: a trip picked at start ("globeTrip"), as if it was tapped.
    LaunchedEffect(tourTrips) {
        val want = MapDebug.globeTrip ?: return@LaunchedEffect
        tourTrips.firstOrNull { it.trip.title.contains(want, ignoreCase = true) }?.let {
            motion.selectedId = it.id
            MapDebug.globeTrip = null
        }
    }
    val currentScene by rememberUpdatedState(scene)
    val currentOnScale by rememberUpdatedState(onScale)
    val currentOnTap by rememberUpdatedState(onTripTap)
    // Bumped once per frame; read only in draw and placement, so a frame never recomposes.
    val tick = remember { mutableLongStateOf(0L) }
    var cardTrip by remember { mutableStateOf<Trip?>(null) }
    var visible by remember { mutableStateOf(true) }
    val box = remember { FloatArray(2) }

    // Sets up the projection for this frame, the same in the loop and the draw.
    fun aim(w: Float, h: Float) {
        val inset = 10f * density
        val radius = min(w, h) / 2f - 2f * density - inset
        motion.radiusPx = radius
        proj.set(-motion.rotation, CENTER_LAT + motion.tilt, w / 2f, h / 2f + inset, (radius * motion.scale).toFloat())
    }

    LaunchedEffect(Unit) {
        var last = System.nanoTime()
        var told = 1.0
        while (isActive) {
            // Scrolled out of sight: stop until it comes back, without a jump.
            if (!visible) {
                snapshotFlow { visible }.first { it }
                last = System.nanoTime()
            }
            withFrameNanos { }
            val nowNs = System.nanoTime()
            val dt = ((nowNs - last) / 1e9).coerceIn(0.001, 0.05)
            last = nowNs
            motion.step(nowNs / 1e6, dt, currentTrips)
            // Only a real change, so a still globe says nothing.
            if (abs(motion.scale - told) > 0.0002) {
                told = motion.scale
                currentOnScale?.invoke(motion.scale.toFloat())
            }
            // The card's dot, projected with this frame's camera.
            val id = motion.cardTripId
            if (id != null && box[0] > 0f) {
                aim(box[0], box[1])
                val at = currentScene.labelAt[id]
                motion.cardVisible = at != null && proj.project(at.first, at.second)
                motion.cardX = proj.px
                motion.cardY = proj.py
                val step = 8f * density
                // Once the camera is bringing the trip in, the card may be as wide as what the route leaves free; else
                // the roomier side of the dot as it stands.
                val free = if (motion.aimId == id && !motion.closeUp && motion.cardSide != 0) cardFree(motion, box[0], density)
                else max(proj.px, box[0] - proj.px) - (9f + NAME_CARD_POINT + NAME_CARD_EDGE) * density
                val room = floor(free / step) * step
                if (room != cardRoom.floatValue) cardRoom.floatValue = room
                // Until the card is there to be seen, which side leaves the trip's own flights and route clear: judged
                // where the camera is going, since the card shows long before it gets there (Mark: Japan's card
                // stood over Japan).
                if (motion.cardVisible && motion.cardOpacity <= CARD_SIDE_LOCK) {
                    val ahead = motion.aimId == id
                    // The camera as it will stand, [turn] degrees further for the card.
                    fun there(turn: Double) =
                        proj.set(motion.aimLon + turn, motion.aimLat, box[0] / 2f, box[1] / 2f + 10f * density, (motion.radiusPx * motion.aimScale).toFloat())
                    if (ahead) there(0.0)
                    if (!ahead || proj.project(at!!.first, at.second)) {
                        val dotX = proj.px
                        motion.cardPref = cardSidePick(currentScene, id, proj, density, dotX, proj.py, motion.cardW, motion.cardH)
                        // Room for the card beside the route: measured with the camera already turned, a few steps at
                        // most, since a turn moves the south of a trip further than its north.
                        if (ahead) repeat(3) {
                            there(motion.cardTurn)
                            if (!proj.project(at!!.first, at.second)) return@repeat
                            val x = proj.px
                            tripSpan(currentScene, id, proj, x, motion)
                            if (motion.cardSide == 0) return@repeat
                            val off = (9f + NAME_CARD_POINT) * density
                            val wide = min(min(motion.cardWish, box[0] * 0.7f), max(90f * density, cardFree(motion, box[0], density)))
                            val right = motion.cardSide > 0
                            val shift = CardSide.shift(
                                x - box[0] / 2f, motion.spanLo, motion.spanHi,
                                if (right) off else -off - wide, if (right) off + wide else -off, box[0] / 2f - NAME_CARD_EDGE * density,
                            )
                            motion.cardTurn += CardSide.turn(x - box[0] / 2f, shift, at.second, motion.radiusPx * motion.aimScale)
                        }
                    }
                    aim(box[0], box[1])
                    proj.project(at!!.first, at.second)
                }
            }
            val shownTour = id?.let { i -> currentTrips.firstOrNull { it.id == i } }
            val shown = shownTour?.trip
            if (cardTrip != shown) cardTrip = shown
            if (box[0] > 0f) {
                aim(box[0], box[1])
                pinFrame.lay(shown?.let { currentPins[it.id] }.orEmpty(), proj, box[0], box[1], density, if (motion.cardOpacity > 0.05f) cardRect else null, dt, shownTour)
            }
            tick.longValue++
        }
    }

    Box(
        modifier
            // Its own layer: a new frame of the globe redraws only the globe, not the page around it.
            .graphicsLayer()
            .onSizeChanged {
                box[0] = it.width.toFloat()
                box[1] = it.height.toFloat()
            }
            .onGloballyPositioned { c ->
                val b = c.boundsInWindow()
                val v = b.width > 1f && b.height > 1f
                if (v != visible) visible = v
            },
    ) {
        val haptics = rememberHaptics()
        Canvas(
            Modifier.fillMaxSize().pointerInput(Unit) {
                awaitEachGesture {
                    val down = awaitFirstDown(requireUnconsumed = false)
                    motion.dragging = true
                    motion.stopFling()
                    motion.lastInteract = System.nanoTime() / 1e6
                    var moved = 0f
                    var pinched = false
                    var prevDist = 0f
                    val tracker = VelocityTracker()
                    tracker.addPosition(down.uptimeMillis, down.position)
                    while (true) {
                        val event = awaitPointerEvent()
                        motion.lastInteract = System.nanoTime() / 1e6
                        val pressed = event.changes.filter { it.pressed }
                        if (pressed.isEmpty()) break
                        if (pressed.size >= 2) {
                            pinched = true
                            val dist = (pressed[0].position - pressed[1].position).getDistance()
                            if (prevDist > 0f && dist > 0f) motion.pinch(dist / prevDist)
                            prevDist = dist
                        } else {
                            prevDist = 0f
                            val c = pressed[0]
                            val d = c.position - c.previousPosition
                            moved += (abs(d.x) + abs(d.y)) / density
                            motion.drag(d.x / density, d.y / density)
                            tracker.addPosition(c.uptimeMillis, c.position)
                        }
                        event.changes.forEach { it.consume() }
                    }
                    motion.dragging = false
                    motion.lastInteract = System.nanoTime() / 1e6
                    if (!pinched && moved <= TAP_SLOP_DP) {
                        aim(size.width.toFloat(), size.height.toFloat())
                        val before = motion.selectedId
                        motion.tap(proj.invert(down.position.x, down.position.y), currentTrips)
                        // A light tick as the name card moves to the trip that was tapped.
                        if (motion.selectedId != null && motion.selectedId != before) haptics(Haptic.Tick)
                    } else if (!pinched) {
                        val v = tracker.calculateVelocity()
                        motion.fling(v.x / density, v.y / density)
                    }
                }
            },
        ) {
            tick.longValue
            aim(size.width, size.height)
            clipRect {
                drawCircle(style.sphere, proj.r, Offset(proj.cx, proj.cy))
                drawLand(fine?.takeIf { motion.scale > 2.2 } ?: rings, proj, style.land, pens)
                drawScene(scene, proj, style, pens, showStops, motion)
                drawJourney(motion, proj, style, pens)
                drawLanding(motion, proj, style, pens)
            }
        }
        cardTrip?.let { trip ->
            pins[trip.id]?.take(PinFrame.MAX)?.forEachIndexed { i, pin ->
                androidx.compose.runtime.key(trip.id, pin.photoId) {
                    PhotoPin(pin, i, trip.color, motion, tick, pinFrame) { currentOnTap?.invoke(trip) }
                }
            }
            NameCard(trip, motion, tick, box, cardRect, cardRoom) { currentOnTap?.invoke(trip) }
        }
    }
}

/**
 * Dotted on the globe only before it starts, as on the web: a trip under way draws its route solid, like a finished one
 * (Mark: a followed trip was dotted). [Trip.upcoming] also holds a trip that is on, for the lists.
 */
internal val Trip.notStarted: Boolean get() = upcoming && (startsInDays ?: 0) > 0

/** A photo of a trip on the globe: where it was taken, and the trip's own app id for it. */
data class GlobePin(val photoId: String, val at: LonLat)

/** Size of a photo on the globe with its ring, and the room between it and its spot, in dp. */
private const val PIN_DP = 64f
private const val PIN_STEM_DP = 16f

/**
 * Where the photos of the trip on show stand this frame: above their spot on a short stem, pushed apart so they never
 * cover each other or the name card (Mark: they overlapped and were hard to see), and eased so they glide, not jump.
 */
private class PinFrame {
    var n = 0
    val ax = FloatArray(MAX)
    val ay = FloatArray(MAX)
    val x = FloatArray(MAX)
    val y = FloatArray(MAX)
    val seen = BooleanArray(MAX)
    private val tx = FloatArray(MAX)
    private val ty = FloatArray(MAX)
    private var placed = ""

    fun lay(pins: List<GlobePin>, proj: Ortho, w: Float, h: Float, density: Float, card: FloatArray?, dt: Double, trip: TourTrip?) {
        n = min(MAX, pins.size)
        val size = PIN_DP * density
        val lift = size / 2 + PIN_STEM_DP * density
        // Around the trip, not on it (Mark: see the trip itself): each photo outward from the trip's middle, just
        // beyond its route, on a stem to its spot.
        var ox = Float.NaN
        var oy = 0f
        var ring = 0f
        if (trip != null && proj.project(trip.groundCentre.first, trip.groundCentre.second)) {
            ox = proj.px
            oy = proj.py
            ring = (proj.r * sin(min(PI / 2, trip.groundSpread * PI / 180))).toFloat() + 6f * density + size / 2
        }
        for (i in 0 until n) {
            seen[i] = proj.project(pins[i].at.first, pins[i].at.second)
            ax[i] = proj.px
            ay[i] = proj.py
        }
        // All taken at about one place (a trip to one city): a fan over that place, evenly, from left to right.
        var reach = 0f
        for (i in 0 until n) for (j in i + 1 until n) reach = max(reach, hypot(ax[j] - ax[i], ay[j] - ay[i]))
        if (n > 1 && reach < size * 0.6f) {
            var mx = 0f
            var my = 0f
            for (i in 0 until n) { mx += ax[i] / n; my += ay[i] / n }
            val step = (150.0 / (n - 1)).coerceAtMost(55.0) * PI / 180
            val gapPx = size + 10f * density
            val out = max(lift + size * 0.25f, (gapPx / (2 * sin(step / 2))).toFloat())
            for (i in 0 until n) {
                val a = -PI / 2 + (i - (n - 1) / 2.0) * step
                tx[i] = mx + (cos(a) * out).toFloat()
                ty[i] = my + (sin(a) * out).toFloat()
            }
        } else for (i in 0 until n) {
            val dx = ax[i] - ox
            val dy = ay[i] - oy
            val d = hypot(dx, dy)
            if (ox.isNaN() || d < 1f) {
                tx[i] = ax[i]
                ty[i] = ay[i] - lift
            } else {
                val out = max(ring, d + lift)
                tx[i] = ox + dx / d * out
                ty[i] = oy + dy / d * out
            }
        }
        val gap = size + 8f * density
        val edge = size / 2 + 6f * density
        repeat(14) {
            for (i in 0 until n) for (j in i + 1 until n) {
                if (!seen[i] || !seen[j]) continue
                var dx = tx[j] - tx[i]
                var dy = ty[j] - ty[i]
                var d = hypot(dx, dy)
                if (d >= gap) continue
                // On the same spot: side by side, the newest on the left.
                if (d < 0.5f) { dx = 1f; dy = 0f; d = 1f }
                val push = (gap - d) / 2
                tx[i] -= dx / d * push; ty[i] -= dy / d * push
                tx[j] += dx / d * push; ty[j] += dy / d * push
            }
            if (card != null && card[2] > 0f) for (i in 0 until n) {
                // Off the name card, the shortest way out.
                val cx = tx[i].coerceIn(card[0], card[0] + card[2])
                val cy = ty[i].coerceIn(card[1], card[1] + card[3])
                val dx = tx[i] - cx
                val dy = ty[i] - cy
                val d = hypot(dx, dy)
                val need = size / 2 + 6f * density
                if (d >= need) continue
                if (d < 0.5f) ty[i] = card[1] - need else { tx[i] = cx + dx / d * need; ty[i] = cy + dy / d * need }
            }
            // Clear of the row with the logo at the top and of the cards over the foot of the globe.
            val top = max(edge, h * 0.2f + size / 2)
            val bottom = max(top, h * 0.8f - size / 2)
            for (i in 0 until n) {
                tx[i] = tx[i].coerceIn(edge, max(edge, w - edge))
                ty[i] = ty[i].coerceIn(top, bottom)
            }
        }
        // A new set starts where it belongs; after that the photos glide to where they are pushed.
        val key = pins.take(n).joinToString { it.photoId }
        val k = if (key != placed) 1f else (1 - 0.0005.pow(dt)).toFloat()
        placed = key
        for (i in 0 until n) {
            x[i] += (tx[i] - x[i]) * k
            y[i] += (ty[i] - y[i]) * k
        }
    }

    companion object {
        const val MAX = 4
    }
}

/** Opacity from which a card keeps its side: it is plain to see by then, and moving would be a jump. */
private const val CARD_SIDE_LOCK = 0.08f

/** [CardSide.pick] for a trip's flight bows and route as they are on screen this frame; the projection is left changed. */
private fun cardSidePick(scene: GlobeScene, id: String, proj: Ortho, density: Float, dotX: Float, dotY: Float, cardW: Float, cardH: Float): Int {
    val runs = ArrayList<FloatArray>()
    // One line may leave the near side and come back: it is cut where it is not seen.
    fun add(pts: DoubleArray, lift: DoubleArray?) {
        var cur = FloatArray(pts.size)
        var n = 0
        for (i in 0 until pts.size / 2) {
            if (proj.project(pts[i * 2], pts[i * 2 + 1], lift?.get(i) ?: 0.0)) {
                cur[n++] = proj.px
                cur[n++] = proj.py
            } else {
                if (n >= 4) runs += cur.copyOf(n)
                n = 0
            }
        }
        if (n >= 4) runs += cur.copyOf(n)
    }
    for (b in scene.bows) if (id in b.tripIds) add(b.pts, b.lift)
    for (r in scene.runs) if (r.trip.id == id) add(r.pts, null)
    // The card's own size once it has been laid out, else about a short name's.
    val reach = if (cardW > 0f) cardW else 150f * density
    val halfH = if (cardH > 0f) cardH / 2f + 4f * density else 24f * density
    return CardSide.pick(runs, dotX, dotY, (9f + NAME_CARD_POINT) * density, reach, halfH)
}

/** How wide (px) the card of the trip on its way in may be: what its route leaves free on the other side of the dot. */
private fun cardFree(motion: GlobeMotion, w: Float, density: Float): Float {
    val other = if (motion.cardSide > 0) max(0f, -motion.spanLo) else max(0f, motion.spanHi)
    return w - other - (9f + NAME_CARD_POINT + 2 * NAME_CARD_EDGE) * density
}

/** [GlobeMotion.spanLo] and spanHi: the trip's own route on screen this frame, left and right of its card's dot. */
private fun tripSpan(scene: GlobeScene, id: String, proj: Ortho, dotX: Float, motion: GlobeMotion) {
    var lo = 0f
    var hi = 0f
    for (r in scene.runs) if (r.trip.id == id) for (i in 0 until r.pts.size / 2) {
        if (!proj.project(r.pts[i * 2], r.pts[i * 2 + 1])) continue
        lo = min(lo, proj.px - dotX)
        hi = max(hi, proj.px - dotX)
    }
    motion.spanLo = lo
    motion.spanHi = hi
}

/** How far photo [index] has come out: one after the other, after the name card. */
private fun pinShown(motion: GlobeMotion, index: Int) = ((motion.cardOpacity - 0.22f - index * 0.13f) / 0.42f).coerceIn(0f, 1f)

/** A spring's end: a little past full size and back, for a photo popping out of its spot. */
private fun popOut(t: Float): Float {
    val c = 1.2f
    val u = t - 1f
    return 1f + (c + 1f) * u * u * u + c * u * u
}

/**
 * One photo on the trip the tour shows: a round photo in a ring of the trip's colour, around the trip. It flies out of
 * the spot where it was taken to its place after the name card, one after the other, and back into it the same way;
 * no line stays between them (Mark: the lines were not nice).
 */
@Composable
private fun PhotoPin(pin: GlobePin, index: Int, color: Color, motion: GlobeMotion, tick: MutableLongState, frame: PinFrame, onTap: () -> Unit) {
    val density = LocalDensity.current.density
    val ring = legibleColor(color, false)
    Box(
        Modifier
            .layout { measurable, _ ->
                val px = (PIN_DP * density).toInt()
                val p = measurable.measure(Constraints.fixed(px, px))
                layout(px, px) {
                    tick.longValue
                    if (index >= frame.n) return@layout
                    // Out of its spot along the stem as it comes.
                    val t = pinShown(motion, index).let { 1f - (1f - it) * (1f - it) }
                    val cx = frame.ax[index] + (frame.x[index] - frame.ax[index]) * t
                    val cy = frame.ay[index] + (frame.y[index] - frame.ay[index]) * t
                    p.place((cx - px / 2f).roundToInt(), (cy - px / 2f).roundToInt())
                }
            }
            .graphicsLayer {
                tick.longValue
                val o = pinShown(motion, index)
                // On the far side of the globe, gone.
                alpha = if (index < frame.n && frame.seen[index]) min(1f, o * 2.5f) else 0f
                val grow = popOut(o).coerceAtLeast(0f)
                scaleX = grow; scaleY = grow
            }
            .clip(CircleShape)
            .background(ring)
            .padding(3.dp)
            .clip(CircleShape)
            .clickable(remember { MutableInteractionSource() }, indication = null) { if (motion.cardOpacity > 0.6f) onTap() },
    ) {
        RemotePhoto(pin.photoId, Modifier.fillMaxSize(), eager = true)
    }
}

/** How far the name card's point sticks out towards its dot, in dp. */
private const val NAME_CARD_POINT = 6f
/** The least room (dp) between the name card and the screen's edge. */
private const val NAME_CARD_EDGE = 16f

/** The name card's outline: a rounded card with a small rounded point in the middle of the side facing the dot. */
private fun nameCardPath(size: androidx.compose.ui.geometry.Size, side: Int, radius: Float, point: Float, density: Float): Path {
    val card = Path().apply {
        addRoundRect(androidx.compose.ui.geometry.RoundRect(0f, 0f, size.width, size.height, androidx.compose.ui.geometry.CornerRadius(radius)))
    }
    if (side == 0) return card
    val mid = size.height / 2
    val half = 6.5f * density
    val edge = if (side > 0) 1f else size.width - 1f
    val tip = if (side > 0) -point else size.width + point
    val lean = (if (side > 0) 1.5f else -1.5f) * density
    val nub = Path().apply {
        moveTo(edge, mid - half)
        quadraticTo(tip + lean, mid - 2.2f * density, tip, mid)
        quadraticTo(tip + lean, mid + 2.2f * density, edge, mid + half)
        close()
    }
    // One outline, so there is no seam where the point meets the card.
    return Path().apply { op(card, nub, androidx.compose.ui.graphics.PathOperation.Union) }
}

/** The name card of the trip on show: it unfolds from the trip's dot and opens the trip. */
@Composable
private fun NameCard(trip: Trip, motion: GlobeMotion, tick: MutableLongState, box: FloatArray, rect: FloatArray, room: androidx.compose.runtime.MutableFloatState, onTap: () -> Unit) {
    val cs = MaterialTheme.colorScheme
    val haptics = rememberHaptics()
    val density = LocalDensity.current.density
    val origin = remember { FloatArray(2) }
    // Which side of the dot the card goes: away from the rest of the trip, so a small trip stays visible
    // (its route runs east of the start: the card goes left). Chosen once when the card appears and then kept,
    // so it never jumps to the other side halfway; a long trip may still be partly covered, which is fine.
    val awayLeft = remember(trip.id) {
        val pts = trip.route.ifEmpty { trip.stops.map { it.at } }
        val start = trip.stops.firstOrNull()?.at ?: pts.firstOrNull()
        start != null && pts.isNotEmpty() && pts.map { it.first }.average() > start.first
    }
    // 0 = not chosen yet, 1 = right, -1 = left. State, so the point is drawn again on the other side when it moves.
    val side = remember(trip.id) { androidx.compose.runtime.mutableIntStateOf(0) }
    // The side is open to the trip's own lines (motion.cardPref) until the card is plain to see, then kept.
    val locked = remember(trip.id) { BooleanArray(1) }
    Column(
        Modifier
            .layout { measurable, constraints ->
                // 9 dp from the dot to the tip of the card's point, and the point itself; the card is never wider
                // than the roomier side of its dot, so it always fits beside it instead of over it (Mark).
                val off = (9f + NAME_CARD_POINT) * density
                // Clear of the screen's edge and the account button (Mark: it ran into both).
                val margin = NAME_CARD_EDGE * density
                // Measured again as the dot moves (the camera zooms in after the card appeared): [room] changes in
                // steps of 8 dp, set by the frame loop.
                // The card's own width, as wide as its name wants, for moving the trip over (below).
                val natural = measurable.maxIntrinsicWidth(Constraints.Infinity).toFloat()
                val p = measurable.measure(Constraints(maxWidth = min(constraints.maxWidth * 0.7f, room.floatValue).coerceAtLeast(90f * density).toInt()))
                layout(p.width, p.height) {
                    tick.longValue
                    // On the chosen side of the dot, kept inside the screen.
                    val w = box[0]
                    val h = box[1]
                    val cardX = motion.cardX
                    val cardY = motion.cardY
                    val fitsLeft = cardX - off - p.width >= margin
                    val fitsRight = cardX + off + p.width <= w - margin
                    val mine = motion.cardTripId == trip.id
                    if (mine) {
                        motion.cardW = p.width.toFloat()
                        motion.cardH = p.height.toFloat()
                    }
                    // The camera is bringing this trip in and will make room for the card on either side.
                    val coming = mine && motion.aimId == trip.id && !motion.closeUp
                    if (!locked[0]) {
                        // The side with the least of the trip's own lines under it, else away from the rest of the trip.
                        val want = when {
                            !mine || motion.cardPref == 0 -> if (awayLeft) -1 else 1
                            else -> motion.cardPref
                        }
                        side.intValue = when {
                            coming -> want
                            want < 0 && fitsLeft -> -1
                            want > 0 && fitsRight -> 1
                            fitsRight -> 1
                            else -> -1
                        }
                        if (mine && motion.cardOpacity > CARD_SIDE_LOCK) locked[0] = true
                    }
                    // The camera can move the dot after the side was chosen (it zooms in on the trip): when the card no
                    // longer fits there it would slide over its own dot and point at nothing (Mark), so it goes to the
                    // other side, where it does fit. Not while the camera holds the trip: it makes that room itself, and
                    // flipped on its last few dp the card lay over the route.
                    if (!coming && side.intValue > 0 && !fitsRight && fitsLeft) side.intValue = -1
                    else if (!coming && side.intValue < 0 && !fitsLeft && fitsRight) side.intValue = 1
                    // For the frame loop, which moves the trip over so its route stands in the middle and the card still
                    // fits; by the card's full width, not what fits now, so it settles instead of chasing its own room.
                    if (mine && side.intValue != 0) {
                        motion.cardSide = side.intValue
                        motion.cardWish = natural
                    }
                    var x = if (side.intValue > 0) cardX + off else cardX - off - p.width
                    x = x.coerceIn(margin, max(margin, w - p.width - margin))
                    val y = (cardY - p.height / 2f).coerceIn(margin, max(margin, h - p.height - margin))
                    origin[0] = (cardX - x) / p.width
                    origin[1] = (cardY - y) / p.height
                    // Where it stands, so the photos keep clear of it.
                    rect[0] = x; rect[1] = y; rect[2] = p.width.toFloat(); rect[3] = p.height.toFloat()
                    p.place(x.roundToInt(), y.roundToInt())
                }
            }
            .graphicsLayer {
                tick.longValue
                val o = motion.cardOpacity
                // Solid a little before it is full size.
                alpha = min(1f, o * 1.5f)
                val grow = 0.18f + 0.82f * o
                scaleX = grow
                scaleY = grow
                transformOrigin = TransformOrigin(origin[0], origin[1])
                // Faded per drawing, not as one picture cut off at the card's edge, so the point outside it shows.
                compositingStrategy = androidx.compose.ui.graphics.CompositingStrategy.ModulateAlpha
            }
            // A small card with a point towards its dot, as on iOS and the web.
            .drawBehind { drawPath(nameCardPath(size, side.intValue, 12.dp.toPx(), NAME_CARD_POINT * density, density), cs.surface.copy(alpha = 0.96f)) }
            .clickable(remember { MutableInteractionSource() }, indication = null) { if (motion.cardOpacity > 0.6f) { haptics(Haptic.Tap); onTap() } }
            .padding(horizontal = 9.dp, vertical = 5.dp),
    ) {
        // A small card (Mark: they were far too wide): one line, a long name ends in dots.
        Text(
            inSentence(trip.title, GLOBE_NAME), maxLines = 1, overflow = TextOverflow.Ellipsis,
            style = TextStyle(fontFamily = Outfit, fontWeight = FontWeight(600), fontSize = 12.5.sp, lineHeight = 15.sp, color = cs.onSurface),
        )
        Text(
            "${trip.month} ${trip.year}", maxLines = 1,
            style = TextStyle(fontFamily = Inter, fontWeight = FontWeight(500), fontSize = 10.5.sp, color = cs.onSurfaceVariant),
        )
    }
}

/** Steps of the horizon where land goes round the back: about 4 degrees. */
private const val RIM_STEP = 4 * PI / 180

internal fun DrawScope.drawLand(rings: List<LandRing>, proj: Ortho, color: Color, pens: Pens) {
    val path = pens.land
    path.rewind()
    path.fillType = PathFillType.EvenOdd
    // How far from the centre of the view the screen reaches, as an angle on the globe: zoomed in, only the land
    // near that part is worked out (the fine coast has many points).
    val corner = max(hypot(proj.cx, proj.cy), hypot(size.width - proj.cx, size.height - proj.cy))
        .let { max(it, max(hypot(proj.cx, size.height - proj.cy), hypot(size.width - proj.cx, proj.cy))) }
    val view = if (corner >= proj.r) PI / 2 else asin((corner / proj.r).toDouble())
    // A band around the screen: points beyond it are pulled onto its edge and a run of them on one side becomes its two
    // ends, so a zoomed-in coast draws only what is near the screen. Inside the screen the shape stays exactly the same.
    val minX = -size.width * 0.5f
    val maxX = size.width * 1.5f
    val minY = -size.height * 0.5f
    val maxY = size.height * 1.5f
    for (ring in rings) {
        val facing = proj.facing(ring.vx, ring.vy, ring.vz)
        if (facing <= ring.minDot) continue
        if (view < PI / 2 && facing <= cos(min(PI, view + ring.reach + 0.035))) continue
        val n0 = ring.pts.size / 2
        if (pens.raw.size < n0 * 2) pens.raw = FloatArray(n0 * 2)
        if (pens.near.size < n0) pens.near = BooleanArray(n0)
        val raw = pens.raw
        val near = pens.near
        val xyz = ring.xyz
        var nearCount = 0
        for (i in 0 until n0) {
            val v = proj.projectUnit(xyz[i * 3], xyz[i * 3 + 1], xyz[i * 3 + 2])
            near[i] = v
            if (v) nearCount++
            raw[i * 2] = proj.px
            raw[i * 2 + 1] = proj.py
        }
        if (nearCount == 0) continue
        // The outline as it shows: the near points, and where it goes round the back, the horizon from where it
        // leaves to where it comes back, the short way (no stretch of coast on Earth runs along more than half of
        // it). Pushing each hidden point onto the rim went wrong for land around the point straight behind the globe
        // (the Americas seen from East Asia): its rim ran all the way round, and Siberia and the Pacific under it
        // showed in each other's colours (Mark).
        var n = 0
        if (nearCount == n0) {
            for (i in 0 until n0) n = pens.put(n, raw[i * 2], raw[i * 2 + 1])
        } else {
            // Start on a near point that follows a hidden one, so each hidden run is met whole.
            var s = 0
            while (!(near[s] && !near[(s + n0 - 1) % n0])) s++
            for (k in 0 until n0) {
                val i = (s + k) % n0
                if (!near[i]) continue
                n = pens.put(n, raw[i * 2], raw[i * 2 + 1])
                val out = (i + 1) % n0
                if (near[out]) continue
                var back = out
                while (!near[back]) back = (back + 1) % n0
                val from = proj.horizonAngle(xyz, i, out)
                val to = proj.horizonAngle(xyz, (back + n0 - 1) % n0, back)
                val turn = ((to - from) % (2 * PI) + 3 * PI) % (2 * PI) - PI
                val steps = max(1, kotlin.math.ceil(abs(turn) / RIM_STEP).toInt())
                for (q in 0..steps) {
                    val a = from + turn * q / steps
                    n = pens.put(n, proj.cx + (cos(a) * proj.r).toFloat(), proj.cy - (sin(a) * proj.r).toFloat())
                }
            }
        }
        if (pens.zones.size < n) pens.zones = IntArray(n)
        val pts = pens.scratch
        val zones = pens.zones
        var common = 15
        for (i in 0 until n) {
            val x = pts[i * 2]
            val y = pts[i * 2 + 1]
            val zone = (if (x < minX) 1 else if (x > maxX) 2 else 0) or (if (y < minY) 4 else if (y > maxY) 8 else 0)
            zones[i] = zone
            common = common and zone
            pts[i * 2] = x.coerceIn(minX, maxX)
            pts[i * 2 + 1] = y.coerceIn(minY, maxY)
        }
        // All of it beyond one edge of the band.
        if (common != 0) continue
        var started = false
        for (i in 0 until n) {
            val z = zones[i]
            val keep = z == 0 || z != zones[(i + n - 1) % n] || z != zones[(i + 1) % n]
            if (!keep) continue
            if (!started) {
                path.moveTo(pts[i * 2], pts[i * 2 + 1])
                started = true
            } else path.lineTo(pts[i * 2], pts[i * 2 + 1])
        }
        if (started) path.close()
    }
    drawPath(path, color)
}

/** Dots grow a little with the zoom, far slower than the globe does. */
private fun dotScale(scale: Double) = min(1.12, 0.75 * scale.pow(0.21)).toFloat()

private fun DrawScope.drawScene(scene: GlobeScene, proj: Ortho, style: GlobeStyle, pens: Pens, showStops: Boolean, motion: GlobeMotion?) {
    val dark = style.dark
    val recedeId = motion?.recedeId
    fun stand(id: String) = motion?.standing(id) ?: 1f
    fun colorOf(trip: Trip): Color {
        val c = scene.colors[trip.id] ?: legibleColor(trip.color, dark)
        return if (recedeId == null) c else recede(c, dark, 1 - stand(trip.id))
    }

    // --- Routes; the trip on show goes last, so it lies on top ---
    for (pass in 0..1) for (run in scene.runs) {
        val mine = run.trip.id == recedeId
        if ((pass == 1) != mine) continue
        val path = pens.path
        path.rewind()
        var open = false
        val pts = run.pts
        for (i in 0 until pts.size / 2) {
            if (!proj.project(pts[i * 2], pts[i * 2 + 1])) {
                open = false
                continue
            }
            if (!open) path.moveTo(proj.px, proj.py) else path.lineTo(proj.px, proj.py)
            open = true
        }
        val fade = 0.34f + 0.66f * stand(run.trip.id)
        val color = colorOf(run.trip)
        if (run.trip.notStarted) drawPath(path, color.copy(alpha = 0.6f * fade), style = pens.upcoming)
        else drawPath(path, color.copy(alpha = 0.95f * fade), style = pens.route)
    }

    // --- Flights: grey dashed bows; a shared one is as present as its most present trip ---
    if (style.flights) for (pass in 0..1) for (bow in scene.bows) {
        val mine = recedeId != null && recedeId in bow.tripIds
        if ((pass == 1) != mine) continue
        val st = bow.tripIds.maxOf { stand(it) }
        val k = 0.3f + 0.7f * st
        val bowColor = if (dark) Color(165, 175, 187, (0.9f * k * 255).roundToInt()) else Color(105, 115, 128, (0.85f * k * 255).roundToInt())
        // Going over the horizon a bow fades away slowly, and behind the globe there is nothing (Mark): it used to go on
        // faintly there, which read as a line right through the earth.
        val n = bow.lift.size
        if (pens.show.size < n) pens.show = FloatArray(n)
        if (pens.scratch.size < n * 2) pens.scratch = FloatArray(n * 2)
        val show = pens.show
        val at = pens.scratch
        var most = 0f
        var least = 1f
        for (i in 0 until n) {
            show[i] = proj.projectSeen(bow.pts[i * 2], bow.pts[i * 2 + 1], bow.lift[i])
            at[i * 2] = proj.px
            at[i * 2 + 1] = proj.py
            most = max(most, show[i])
            least = min(least, show[i])
        }
        if (most <= 0f) continue
        if (least >= 1f) {
            val path = pens.path
            path.rewind()
            for (i in 0 until n) if (i == 0) path.moveTo(at[0], at[1]) else path.lineTo(at[i * 2], at[i * 2 + 1])
            drawPath(path, bowColor, style = pens.bow)
        } else {
            for (p in pens.fading) p.rewind()
            fadingDashes(at, show, n, 2f * density, 7f * density) { level, x1, y1, x2, y2 ->
                pens.fading[level].moveTo(x1, y1)
                pens.fading[level].lineTo(x2, y2)
            }
            for (level in 1..BOW_LEVELS) if (!pens.fading[level].isEmpty) {
                drawPath(pens.fading[level], bowColor.copy(alpha = bowColor.alpha * level / BOW_LEVELS), style = pens.bowFading)
            }
        }
    }

    // Airports with no dot of their own nearby: a small grey point.
    val airportColor = if (dark) Color(150, 160, 172, (0.9f * 255).roundToInt()) else Color(120, 128, 140, (0.85f * 255).roundToInt())
    if (style.flights) for (i in 0 until scene.airports.size / 2) {
        if (proj.project(scene.airports[i * 2], scene.airports[i * 2 + 1])) drawCircle(airportColor, 2.6f * density, Offset(proj.px, proj.py))
    }

    val ds = if (motion == null) 0.75f else dotScale(motion.scale)

    // Instellingen › Voorkeuren › Globe › Altijd: every trip's stops, quietly, besides the one on show.
    if (!showStops && UiPrefs.globeStopsAlways) for (trip in scene.trips) {
        if ((motion?.stopReveal?.get(trip.id) ?: 0f) >= 0.012f) continue
        val stops = scene.freeStops[trip.id] ?: continue
        val color = colorOf(trip)
        val rimColor = if (dark) Color(20, 25, 32, 166) else Color(255, 255, 255, 230)
        for (s in stops) {
            if (!proj.project(s.first, s.second)) continue
            val at = Offset(proj.px, proj.py)
            drawCircle(color, 2.6f * density * ds, at, alpha = 0.9f)
            drawCircle(rimColor, 2.6f * density * ds, at, alpha = 0.9f, style = pens.stopRim)
        }
    }
    // Your own position while tracking (Instellingen › Voorkeuren › Eigen locatie › Ook op de homepage).
    val self = Tracker.lastFix
    if (UiPrefs.selfOnHome && Tracker.tripId != null && self != null && proj.project(self.first, self.second)) {
        val at = Offset(proj.px, proj.py)
        drawCircle(Color.White, 6.5f * density, at)
        drawCircle(Color(0xFF3B82F6), 4.6f * density, at)
    }
    // The stops in between, only on an open trip.
    if (showStops) for (trip in scene.trips) for (stop in trip.stops) {
        if (!proj.project(stop.at.first, stop.at.second)) continue
        val at = Offset(proj.px, proj.py)
        drawCircle(if (dark) Color(0xB3141920) else Color(0xD9FFFFFF), 3.6f * density, at)
        drawCircle(legibleColor(trip.color, dark), 2.4f * density, at)
    }
    // On the touring globe: the stops of the trip on show, one after another in travel order.
    else if (motion != null) for (trip in scene.trips) {
        val reveal = motion.stopReveal[trip.id] ?: continue
        if (reveal < 0.012f) continue
        val stops = scene.freeStops[trip.id] ?: continue
        if (stops.isEmpty()) continue
        val color = colorOf(trip)
        val rimColor = if (dark) Color(20, 25, 32, 166) else Color(255, 255, 255, 230)
        val head = reveal * ((stops.size - 1) * 0.06f + 0.45f)
        stops.forEachIndexed { i, s ->
            // Read before anything can skip the dot, so one that turned out of sight while ringing does not ring on.
            val ring = motion.flare(s.first, s.second)
            val local = ((head - i * 0.06f) / 0.45f).coerceIn(0f, 1f)
            if (local <= 0f || !proj.project(s.first, s.second)) return@forEachIndexed
            // Ease-out-back: it overshoots a touch and settles.
            val k = local - 1
            val pop = 1 + 2.3f * k * k * k + 1.5f * k * k
            // Reached by the light: it swells and a ring leaves its edge, fading on its way out (as on the web).
            val r = 3.1f * density * ds * pop * (1 + 0.5f * swellOf(ring))
            val a = min(1f, local * 1.6f)
            val at = Offset(proj.px, proj.py)
            if (ring >= 0f) drawCircle(
                color, r + (1.2f + 8f * ring) * density, at, alpha = a * 0.6f * (1 - ring).pow(1.4f),
                style = Stroke(1.8f * density * (1 - ring)),
            )
            drawCircle(color, r, at, alpha = a)
            drawCircle(rimColor, r, at, alpha = a, style = pens.stopRim)
        }
    }

    for (place in scene.places) {
        if (!proj.project(place.at.first, place.at.second)) continue
        val at = Offset(proj.px, proj.py)
        // Reached by the light: the dot swells and throws a ring; after a landing two, a beat after touchdown.
        val ring = motion?.flare(place.at.first, place.at.second) ?: -1f
        val dotRadius = 4.5f * ds * density * (1 + 0.4f * swellOf(ring))
        // While a trip is on show, every dot it touches holds its colour.
        val trip = place.members.firstOrNull { it.id == motion?.active?.id } ?: place.members.first()
        val color = colorOf(trip)
        if (ring >= 0f) drawCircle(
            color, dotRadius + (1.5f + 10f * ring) * density, at, alpha = 0.6f * (1 - ring).pow(1.4f),
            style = Stroke(2f * density * (1 - ring)),
        )
        drawCircle(color, dotRadius, at)
        if (trip.notStarted) {
            drawCircle(if (dark) Color(235, 240, 247, 250) else Color.White, dotRadius, at, style = pens.upRing)
        } else {
            drawCircle(if (dark) Color(20, 25, 32, 179) else Color(255, 255, 255, 217), dotRadius, at, style = pens.rim)
        }
    }
}

/** How much a ringing dot is swollen: once up and back per ring. */
private fun swellOf(ring: Float): Float = if (ring >= 0f) sin(PI * ring).toFloat() else 0f

private val headScratch = DoubleArray(5)
private val ribbon = FloatArray(29 * 2)
private val ribbonT = FloatArray(29)
private val ribbonAir = BooleanArray(29)

/**
 * The trip on show, travelled: a head of light with a fading ribbon along the
 * ground, a grey contrail and a small plane along a flight, or two rings for a
 * city trip with no route to run.
 */
private fun DrawScope.drawJourney(motion: GlobeMotion, proj: Ortho, style: GlobeStyle, pens: Pens) {
    motion.headSeen = false
    val act = motion.active ?: return
    val dark = style.dark
    val glow = legibleColor(act.trip.color, dark)
    val total = act.total
    if (act.legs.isEmpty() || total <= RIBBON_MIN_DEG) {
        drawCityRings(act, motion, proj, glow)
        return
    }
    val trail = motion.trailOf(act)
    val s = headScratch
    // From the head back to where the tail is: shorter while the head waits at a stop and the tail runs into it.
    val span = max(0.0, motion.glowDist - motion.tailDist)
    // Fading as it shortens, so arriving reads as the light running on and going out, not a streak left behind.
    val left = min(1.0, span / max(trail, 1e-6)).toFloat()
    // Where the head is, for the dots to ring as it reaches them: only a head on the near side counts.
    if (motion.glowDist <= total && act.at(motion.glowDist, s) && proj.project(s[0], s[1])) motion.headSeen = true

    // Sampled head to tail; a sample off the route is dropped, so the ribbon slides on and off.
    var n = 0
    for (i in 0..28) {
        val t = i / 28.0
        val d = motion.glowDist - span * t
        if (d < 0 || d > total) continue
        if (!act.at(d, s)) continue
        val flying = s[2] > 0.5
        val leg = act.legs[s[4].toInt()]
        val lift = if (flying) bowLift(leg.len, s[3]) else 0.0
        if (!proj.project(s[0], s[1], lift)) continue
        ribbon[n * 2] = proj.px
        ribbon[n * 2 + 1] = proj.py
        ribbonT[n] = t.toFloat()
        ribbonAir[n] = flying
        n++
    }
    // Behind a plane the trail is a contrail: grey and thin.
    val contrail = if (dark) Color(186, 195, 205) else Color(128, 137, 148)
    for (pass in 0..1) {
        val width = (if (pass == 0) 9f else 2.8f) * density
        val peak = if (pass == 0) 0.22f else 0.95f
        for (i in 1 until n) {
            val ax = ribbon[(i - 1) * 2]
            val ay = ribbon[(i - 1) * 2 + 1]
            val bx = ribbon[i * 2]
            val by = ribbon[i * 2 + 1]
            // A segment that leapt across the globe.
            if (hypot(bx - ax, by - ay) > 60 * density) continue
            val fade = (1 - ribbonT[i]) * (1 - ribbonT[i])
            val air = ribbonAir[i]
            val c = if (air) contrail else glow
            drawLine(c, Offset(ax, ay), Offset(bx, by), width, StrokeCap.Round, alpha = peak * fade * left * (if (air) 0.45f else 1f))
        }
    }

    // In the air the head is a plane, flying the bow it drew.
    if (motion.glowDist > total || !act.at(motion.glowDist, s) || s[2] < 0.5) {
        motion.planeAngle = Float.NaN
        return
    }
    val leg = act.legs[s[4].toInt()] as FlightLeg
    val f = s[3]
    if (!proj.project(s[0], s[1], bowLift(leg.len, f))) return
    val hx = proj.px
    val hy = proj.py
    // Heading from a step either way along the same curve.
    val fa = min(1.0, f + 0.01)
    val fb = max(0.0, f - 0.01)
    slerp(leg.a, leg.b, fa, s)
    val okA = proj.project(s[0], s[1], bowLift(leg.len, fa))
    val ax = proj.px
    val ay = proj.py
    slerp(leg.a, leg.b, fb, s)
    val okB = proj.project(s[0], s[1], bowLift(leg.len, fb))
    val target = if (okA && okB) atan2(ay - proj.py, ax - proj.px) else 0f
    val prev = motion.planeAngle
    motion.planeAngle = if (prev.isNaN()) target else {
        // The shortest way round, eased so it never twitches under the moving camera.
        val delta = ((target - prev + PI.toFloat() * 3) % (PI.toFloat() * 2)) - PI.toFloat()
        prev + delta * (1 - 0.0001.pow(motion.dt)).toFloat()
    }
    drawPlane(hx, hy, motion.planeAngle, min(f, 1 - f).toFloat(), dark, pens)
}

/** The small grey plane at [hx], [hy], nose along [angle]: small at both gates, full size in the cruise, fading over the same stretch ([ends] is how far it is from the nearer gate). */
private fun DrawScope.drawPlane(hx: Float, hy: Float, angle: Float, ends: Float, dark: Boolean, pens: Pens) {
    val size = 8f * density * (0.5f + 0.5f * min(1f, ends / 0.2f))
    val alpha = min(1f, ends / 0.07f)
    if (alpha <= 0.01f) return
    val planeColor = if (dark) Color(0xFFCDD5DE) else Color(0xFF79838F)
    translate(hx, hy) {
        rotateRad(angle, Offset.Zero) {
            scale(size, size, Offset.Zero) {
                // A soft shadow below lifts it off the map.
                translate(0f, 1.2f * density / size) { drawPath(pens.plane, Color(10, 14, 20), alpha = 0.22f * alpha) }
                drawPath(pens.plane, planeColor, alpha = alpha)
            }
        }
    }
}

/**
 * A plane finishing a flight nobody is watching any more: it lands where it was going with a stub of contrail behind
 * it, so tapping another trip does not make it vanish over the sea (as on the web).
 */
private fun DrawScope.drawLanding(motion: GlobeMotion, proj: Ortho, style: GlobeStyle, pens: Pens) {
    val l = motion.landing ?: return
    val s = headScratch
    val f = l.f
    slerp(l.a, l.b, f, s)
    if (!proj.project(s[0], s[1], bowLift(l.len, f))) return
    val hx = proj.px
    val hy = proj.py
    val contrail = if (style.dark) Color(186, 195, 205) else Color(128, 137, 148)
    for (i in 1..6) {
        val back = f - 0.06 * i / 6
        val next = f - 0.06 * (i - 1) / 6
        if (back < 0) break
        slerp(l.a, l.b, back, s)
        if (!proj.project(s[0], s[1], bowLift(l.len, back))) continue
        val x1 = proj.px
        val y1 = proj.py
        slerp(l.a, l.b, next, s)
        if (!proj.project(s[0], s[1], bowLift(l.len, next))) continue
        drawLine(contrail, Offset(x1, y1), Offset(proj.px, proj.py), 2.4f * density, StrokeCap.Round, alpha = 0.4f * (1 - i / 6f))
    }
    val fa = min(1.0, f + 0.01)
    val fb = max(0.0, f - 0.01)
    slerp(l.a, l.b, fa, s)
    val okA = proj.project(s[0], s[1], bowLift(l.len, fa))
    val ax = proj.px
    val ay = proj.py
    slerp(l.a, l.b, fb, s)
    val okB = proj.project(s[0], s[1], bowLift(l.len, fb))
    val angle = if (okA && okB) atan2(ay - proj.py, ax - proj.px) else 0f
    drawPlane(hx, hy, angle, min(f, 1 - f).toFloat(), style.dark, pens)
}

/** A city trip: a breathing halo and two rings a beat apart. */
private fun DrawScope.drawCityRings(act: TourTrip, motion: GlobeMotion, proj: Ortho, glow: Color) {
    val spot = act.segments.firstOrNull()?.firstOrNull() ?: act.anchor
    if (!proj.project(spot.first, spot.second)) return
    val at = Offset(proj.px, proj.py)
    val period = 2800.0
    val breathe = (0.5 + 0.5 * sin(motion.now / period * PI * 2)).toFloat()
    val haloR = (14 + breathe * 5) * density
    drawCircle(
        Brush.radialGradient(
            0f to glow.copy(alpha = 0.26f + breathe * 0.12f), 0.55f to glow.copy(alpha = 0.1f), 1f to glow.copy(alpha = 0f),
            center = at, radius = haloR,
        ),
        haloR, at,
    )
    for (offset in doubleArrayOf(0.0, 0.5)) {
        val x = motion.now / period + offset
        val phase = (x - floor(x)).toFloat()
        // Ease-out quart: quick out of the dot, then drifting.
        val e = 1 - (1 - phase).pow(4)
        val r = (5.5f + e * 21f) * density
        val a = 0.6f * min(1f, phase * 3) * (1 - e)
        drawCircle(glow, r, at, alpha = a, style = Stroke(max(0.6f, 2.4f * (1 - e)) * density))
    }
}
