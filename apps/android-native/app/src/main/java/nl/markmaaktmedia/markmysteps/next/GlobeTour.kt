package nl.markmaaktmedia.markmysteps.next

import kotlin.math.PI
import kotlin.math.abs
import kotlin.math.acos
import kotlin.math.atan2
import kotlin.math.cos
import kotlin.math.exp
import kotlin.math.hypot
import kotlin.math.max
import kotlin.math.min
import kotlin.math.pow
import kotlin.math.sin
import kotlin.math.sqrt

/*
 * The home globe's motion, after GlobeBackdrop.tsx: the camera springs, the
 * idle sweep, the auto tour (a wide overview, then one trip framed while a
 * light runs its journey, then back out) and the tapped trip. Plain state,
 * stepped once per frame by Globe.kt, which does all the drawing.
 */

internal const val CENTER_LAT = 38.0
/** How far a pinch goes; the tour itself never passes about 3.4. */
private const val MAX_ZOOM = 12.0
private const val IDLE_MS = 1400.0
private const val OVERVIEW_MS = 6000.0
private const val FOCUS_MS = 6500.0
/** Gentle idle sweep, in degrees per 60 Hz frame as on the web. */
private const val SWEEP = 0.02
/** Standing still after landing somewhere: two rings' worth on the web. */
private const val AIR_ARRIVAL_MS = 2700.0
private const val TAKEOFF_MS = 800.0
private const val LAYOVER_MS = 450.0
private const val END_MS = 1500.0
/**
 * A beat between wheels-down and the dot's first ring, so the ring reads as the place greeting the plane rather than
 * as part of the landing. Only landings get it: on the ground a place answers the moment the light arrives.
 */
private const val FLARE_DELAY_MS = 420.0
/** How long one ring out of a dot lasts, in seconds; two fit in the stand after a landing. */
private const val RING_S = 0.95
/** Shorter than this a journey is a city trip: rings instead of a light. */
internal const val RIBBON_MIN_DEG = 1.2
private const val PAUSE_DEG = 1.2
private const val LEG_JOIN_DEG = 0.8
/** Within this of where a journey starts or stops (about 120 km, as on the server), a planned flight lands or leaves there. */
private const val END_FLIGHT_DEG = 1.08
private const val FLY_GAP_DEG = 3.5
/** Moved further than this (dp) it was a drag, not a tap. */
internal const val TAP_SLOP_DP = 8f

internal sealed class JourneyLeg {
    abstract val len: Double
}

internal class GroundLeg(val pts: List<LonLat>, val cum: DoubleArray, override val len: Double) : JourneyLeg()

internal class FlightLeg(val a: LonLat, val b: LonLat, override val len: Double, val layoverAfter: Boolean) : JourneyLeg()

private fun groundLeg(pts: List<LonLat>): GroundLeg {
    val cum = DoubleArray(pts.size)
    for (i in 1 until pts.size) cum[i] = cum[i - 1] + angle(pts[i - 1], pts[i])
    return GroundLeg(pts, cum, cum.last())
}

private fun JourneyLeg.start(): LonLat = if (this is GroundLeg) pts.first() else (this as FlightLeg).a
private fun JourneyLeg.end(): LonLat = if (this is GroundLeg) pts.last() else (this as FlightLeg).b

/** Closes the gaps between legs so the light never jumps; a wide one was flown. */
private fun stitch(legs: List<JourneyLeg>): List<JourneyLeg> {
    val out = ArrayList<JourneyLeg>()
    for (leg in legs) {
        val prev = out.lastOrNull()
        if (prev != null) {
            val from = prev.end()
            val to = leg.start()
            val gap = angle(from, to)
            if (gap > FLY_GAP_DEG) out += FlightLeg(from, to, gap, false)
            else if (gap > 0.05) out += groundLeg(listOf(from, to))
        }
        out += leg
    }
    return out
}

internal class Arrival(val at: Double, val ms: Double)

/** A point on the great circle from [a] to [b], [f] of the way along. */
internal fun slerp(a: LonLat, b: LonLat, f: Double, out: DoubleArray) {
    val rad = PI / 180
    val l1 = a.first * rad
    val p1 = a.second * rad
    val l2 = b.first * rad
    val p2 = b.second * rad
    val x1 = cos(p1) * cos(l1)
    val y1 = cos(p1) * sin(l1)
    val z1 = sin(p1)
    val x2 = cos(p2) * cos(l2)
    val y2 = cos(p2) * sin(l2)
    val z2 = sin(p2)
    val omega = acos((x1 * x2 + y1 * y2 + z1 * z2).coerceIn(-1.0, 1.0))
    if (omega < 1e-9) {
        out[0] = a.first
        out[1] = a.second
        return
    }
    val s1 = sin((1 - f) * omega) / sin(omega)
    val s2 = sin(f * omega) / sin(omega)
    val x = s1 * x1 + s2 * x2
    val y = s1 * y1 + s2 * y2
    val z = s1 * z1 + s2 * z2
    out[0] = atan2(y, x) / rad
    out[1] = atan2(z, sqrt(x * x + y * y)) / rad
}

/**
 * The server's order, with a planned flight it left out put at the end it belongs to, as the server does now too:
 * one that leaves where the journey stops on the ground is the way home, one that lands where it starts on the
 * ground the way out. A recording switched off at the gate had no flight home, so the plane never flew back.
 */
internal fun withEndFlights(journey: List<JourneyPart>, flights: List<List<LonLat>>): List<JourneyPart> {
    val first = journey.firstOrNull()?.points?.firstOrNull() ?: return journey
    val last = journey.last().points.lastOrNull() ?: return journey
    val openStart = !journey.first().flight
    val openEnd = !journey.last().flight
    val known = journey.filter { it.flight && it.points.size >= 2 }
    val before = ArrayList<JourneyPart>()
    val after = ArrayList<JourneyPart>()
    for (f in flights) {
        if (f.size < 2) continue
        if (known.any { angle(it.points.first(), f.first()) < 0.1 && angle(it.points.last(), f.last()) < 0.1 }) continue
        // A flight between the two ends (recorded from arrival, driven home) goes to the end it is nearest.
        val toEnd = if (openEnd) angle(f.first(), last) else Double.MAX_VALUE
        val toStart = if (openStart) angle(f.last(), first) else Double.MAX_VALUE
        if (toEnd < END_FLIGHT_DEG && toEnd <= toStart) after += JourneyPart(true, f)
        else if (toStart < END_FLIGHT_DEG) before += JourneyPart(true, f)
    }
    return before + journey + after
}

/** A trip as the tour sees it: where to look, how far in, and its journey in order. */
internal class TourTrip(val trip: Trip) {
    val id = trip.id
    // A server trip's route falls back to its stops when nothing was recorded; the web
    // has no path then, so neither does the journey here. Demo trips only have `route`.
    val segments: List<List<LonLat>> = when {
        trip.remoteId != null -> trip.segments
        trip.segments.isNotEmpty() -> trip.segments
        trip.route.size >= 2 -> listOf(trip.route)
        else -> emptyList()
    }
    val flights: List<List<LonLat>> = trip.flightLegs.ifEmpty { trip.flights.map { listOf(it.first, it.second) } }
    // The trip's own dot when one was placed by hand (trip settings), else where its route starts.
    val anchor: LonLat = trip.marker ?: trip.route.firstOrNull { !AirportPref.isHome(it) } ?: trip.stops.firstOrNull()?.at ?: trip.route.firstOrNull() ?: HomeAirport
    val size: Double = trip.km?.takeIf { it > 0 }?.toDouble() ?: (trip.days * 40.0)

    /** What a tap can hit: the route, the stops and the far ends of flights. */
    val hitPoints: List<LonLat> = buildList {
        add(anchor)
        segments.forEach { addAll(it) }
        addAll(trip.stopDots)
        for (f in flights) for (p in listOf(f.first(), f.last())) if (!AirportPref.isHome(p)) add(p)
    }

    /** The middle of everything the trip touches, as unit vectors (safe across the date line). */
    val centre: LonLat
    val spread: Double
    /** The same for the trip on the ground only, without the flights there and back (a close look). */
    val groundCentre: LonLat
    val groundSpread: Double

    init {
        val all = middle(segments.flatten() + flights.flatten())
        centre = all.first
        spread = all.second
        val ground = segments.flatten().takeIf { it.size >= 2 }?.let(::middle) ?: all
        groundCentre = ground.first
        groundSpread = ground.second
    }

    private fun middle(points: List<LonLat>): Pair<LonLat, Double> {
        if (points.isEmpty()) return anchor to 0.0
        val rad = PI / 180
        var x = 0.0
        var y = 0.0
        var z = 0.0
        for ((lng, lat) in points) {
            x += cos(lat * rad) * cos(lng * rad)
            y += cos(lat * rad) * sin(lng * rad)
            z += sin(lat * rad)
        }
        val c = atan2(y, x) / rad to atan2(z, hypot(x, y)) / rad
        return c to points.maxOf { angle(c, it) }
    }

    /**
     * The journey in the order it was travelled. When the server sent that order (Trip.journey) it is taken as it is,
     * as on the web: it walked the stops in order and knows. Otherwise path and flights are chained by matching ends,
     * the first leg being the one nothing ends at.
     */
    val legs: List<JourneyLeg> by lazy {
        if (trip.journey.isNotEmpty()) {
            val ordered = ArrayList<JourneyLeg>()
            for (part in withEndFlights(trip.journey, flights)) {
                val pts = part.points
                if (part.flight) {
                    // Each hop on its own: a layover is a place the plane touches down, not one it flies over.
                    for (i in 1 until pts.size) ordered += FlightLeg(pts[i - 1], pts[i], angle(pts[i - 1], pts[i]), i < pts.size - 1)
                } else if (pts.size >= 2) ordered += groundLeg(pts)
            }
            return@lazy stitch(ordered)
        }
        val all = ArrayList<JourneyLeg>()
        for (seg in segments) if (seg.size >= 2) all += groundLeg(seg)
        for (it in flights) for (i in 1 until it.size) {
            all += FlightLeg(it[i - 1], it[i], angle(it[i - 1], it[i]), i < it.size - 1)
        }
        if (all.size <= 1) return@lazy all
        val rest = all.toMutableList()
        var first = rest.indexOfFirst { leg -> rest.all { o -> o === leg || angle(o.end(), leg.start()) > LEG_JOIN_DEG } }
        // A trip there and back has no leg that nothing ends at: then it starts with the leg that leaves
        // nearest home (the way out), never with the way back.
        if (first < 0) first = rest.indices.minByOrNull { angle(rest[it].start(), HomeAirport) } ?: 0
        val chain = arrayListOf(rest.removeAt(first))
        while (rest.isNotEmpty()) {
            val tail = chain.last().end()
            var best = 0
            var bestD = Double.MAX_VALUE
            rest.forEachIndexed { i, l ->
                val d = angle(tail, l.start())
                if (d < bestD) {
                    bestD = d
                    best = i
                }
            }
            chain += rest.removeAt(best)
        }
        stitch(chain)
    }

    val total: Double by lazy { legs.sumOf { it.len } }

    /** Where the light waits between legs: a landing, a layover, a take-off. */
    val arrivals: List<Arrival> get() = stands.first

    /** How far into the journey the places flown into sit (the last stop too, when a flight ends there). */
    val airMarks: DoubleArray get() = stands.second

    private val stands: Pair<List<Arrival>, DoubleArray> by lazy {
        val out = ArrayList<Arrival>()
        val air = ArrayList<Double>()
        if (legs.lastOrNull() is FlightLeg) air += total
        var walked = 0.0
        var carriedAir = false
        for (i in 0 until legs.size - 1) {
            walked += legs[i].len
            if (legs[i + 1].len <= 0.25) {
                val hop = legs[i]
                if (hop is FlightLeg && !hop.layoverAfter) carriedAir = true
                continue
            }
            val here = legs[i]
            val layover = here is FlightLeg && here.layoverAfter
            val byAir = (here is FlightLeg && !layover) || carriedAir
            carriedAir = false
            val takingOff = legs[i + 1] is FlightLeg
            if (byAir) air += walked
            val ms = when {
                layover -> LAYOVER_MS
                byAir -> AIR_ARRIVAL_MS
                takingOff -> TAKEOFF_MS
                else -> 0.0
            }
            if (ms > 0) out += Arrival(walked, ms)
        }
        out to air.toDoubleArray()
    }

    /**
     * Points along the journey as unit vectors with how far into it each lies (x, y, z, distance), so a dot can be
     * asked whether the light has reached it: along the journey, not across the map, or a city a flight merely passes
     * over would ring before the plane got there (web: journeyMarks).
     */
    private val marks: DoubleArray by lazy {
        val out = ArrayList<Double>()
        fun add(p: LonLat, d: Double) {
            val la = p.second * PI / 180
            val lo = p.first * PI / 180
            out += cos(la) * cos(lo); out += cos(la) * sin(lo); out += sin(la); out += d
        }
        var walked = 0.0
        for (leg in legs) {
            if (leg is GroundLeg) {
                // A recorded route can be hundreds of points; one in every few is plenty to place a dot along it.
                val step = max(1, (leg.pts.size + 119) / 120)
                var i = 0
                while (i < leg.pts.size) { add(leg.pts[i], walked + leg.cum[i]); i += step }
                add(leg.pts.last(), walked + leg.len)
            } else {
                leg as FlightLeg
                add(leg.a, walked)
                add(leg.b, walked + leg.len)
            }
            walked += leg.len
        }
        out.toDoubleArray()
    }

    /**
     * How far into the journey a dot at [lon], [lat] sits, or NaN when it is not on it. The earliest point that comes
     * near it, not the nearest: a flight leaving a city curves back over it, and that later point would have the ring
     * come long after the plane had left. Near is within 0.6 degrees, or a little further than the journey ever comes
     * (up to 1.2) for a dot off the route. Not 1.2 for all: Agrigento counted as reached when the plane landed at
     * Palermo, and rang at the same moment as Palermo itself.
     */
    fun distOf(lon: Double, lat: Double): Double {
        val la = lat * PI / 180
        val lo = lon * PI / 180
        val x = cos(la) * cos(lo)
        val y = cos(la) * sin(lo)
        val z = sin(la)
        val m = marks
        var closest = -2.0
        var i = 0
        while (i < m.size) {
            closest = max(closest, m[i] * x + m[i + 1] * y + m[i + 2] * z)
            i += 4
        }
        val closestDeg = acos(closest.coerceIn(-1.0, 1.0)) * 180 / PI
        if (closestDeg > 1.2) return Double.NaN
        val near = cos(min(1.2, max(0.6, closestDeg + 0.3)) * PI / 180)
        var at = Double.NaN
        i = 0
        while (i < m.size) {
            if (m[i] * x + m[i + 1] * y + m[i + 2] * z >= near && (at.isNaN() || m[i + 3] < at)) at = m[i + 3]
            i += 4
        }
        return at
    }

    /** One pass for anything that shows itself as it goes, two for a plain A to B. */
    val runsNeeded: Int by lazy {
        if (legs.any { it is FlightLeg } || arrivals.size >= 2) 1 else if (total > 40) 1 else 2
    }

    /**
     * Where the head is [d] degrees into the journey. Writes lon, lat, flying
     * (1 or 0), the fraction into its leg and the leg's index into [out].
     */
    fun at(d: Double, out: DoubleArray): Boolean {
        if (legs.isEmpty()) return false
        val want = d.coerceIn(0.0, total)
        var acc = 0.0
        for (i in legs.indices) {
            val leg = legs[i]
            if (want > acc + leg.len && i < legs.size - 1) {
                acc += leg.len
                continue
            }
            val f = if (leg.len > 0) ((want - acc) / leg.len).coerceIn(0.0, 1.0) else 0.0
            out[3] = f
            out[4] = i.toDouble()
            if (leg is GroundLeg) {
                val along = f * leg.len
                var k = 0
                while (k < leg.cum.size - 1 && leg.cum[k + 1] < along) k++
                val a = leg.pts[k]
                val b = leg.pts.getOrElse(k + 1) { a }
                val span = leg.cum.getOrElse(k + 1) { leg.cum[k] } - leg.cum[k]
                val g = if (span > 0) (along - leg.cum[k]) / span else 0.0
                out[0] = a.first + (b.first - a.first) * g
                out[1] = a.second + (b.second - a.second) * g
                out[2] = 0.0
            } else {
                leg as FlightLeg
                slerp(leg.a, leg.b, f, out)
                out[2] = 1.0
            }
            return true
        }
        return false
    }
}

/** A dot's rings as the light reaches it: how far into its ring it is, or -1 once it has had one (NaN: not yet). */
internal class Flare(val lon: Double, val lat: Double) {
    var ring = Float.NaN
    /** After a landing: when its first ring may start. */
    var wait = Double.NaN
    /** The frame it was last stepped in, so drawing twice in one frame does not run it twice. */
    var frame = -1.0
    var shown = -1f
}

/** A flight under way: from [a] to [b], [f] of the way along, [rate] of it a second. */
internal class Flight(val leg: FlightLeg) {
    val a get() = leg.a
    val b get() = leg.b
    val len get() = leg.len
    var f = 0.0
    var rate = 0.0
}

/** A dot's key for its rings: where it is in the world, to about a kilometre, so the turning globe keeps it. */
internal fun flareKey(lon: Double, lat: Double): Long =
    (kotlin.math.round(lon * 100).toLong() shl 32) or (kotlin.math.round(lat * 100).toLong() and 0xffffffffL)

/** Everything that moves on the home globe, stepped once per frame. */
internal class GlobeMotion(startLon: Double) {
    var now = 0.0
    var dt = 1 / 60.0
    var rotation = -startLon
    var tilt = 0.0
    var scale = 1.0
    /** Frames a trip so it fills the globe instead of a fixed range (the guest's home, Mark: zoom in to see the trip). */
    var closeUp = false
    private var targetScale = 1.0
    private var scaleV = 0.0
    private var tiltV = 0.0
    private var rotV = 0.0
    private var sweepDir = 1
    var dragging = false
    /** Long ago, so the globe starts out idle. */
    var lastInteract = -1e9
    // Inertia after a drag (not on the web, which simply stops).
    private var flingRot = 0.0
    private var flingTilt = 0.0

    private var tourPhase = 0
    private var phaseStart = 0.0
    private var tourIdx = 0
    private var lastFocusId: String? = null
    private val tourQueue = ArrayDeque<String>()
    var selectedId: String? = null

    var glowDist = 0.0
    /**
     * Where the light's tail is, behind the head. Not a fixed length behind it: when the head waits at a stop the
     * tail keeps going and slides into the stop, fading as it goes, instead of hanging there frozen until the head
     * moves on (Mark). Leaving the stop, the tail grows out of it again.
     */
    var tailDist = 0.0
    private var glowRuns = 0
    private var glowRunsNeeded = 2
    private var holdUntil = 0.0
    private var glowTripId: String? = null

    /** The trip on show: the tapped one, else the one the tour frames. */
    var active: TourTrip? = null
        private set
    /** 0 = every trip equal, 1 = one shown and the rest stepped back. */
    var focus = 0f
        private set
    var recedeId: String? = null
        private set
    val stopReveal = HashMap<String, Float>()
    /** The plane's heading in degrees, eased; NaN while on the ground. */
    var planeAngle = Float.NaN
    /** The head of the light is on the near side (set by the drawing): only a light you can see makes dots ring. */
    var headSeen = false
    /** Where the light stands still right now (a landing, a layover, the end), while it does. */
    private var holdPoint: LonLat? = null
    /** Per dot (flareKey): its rings as the light reaches it. */
    private val flares = HashMap<Long, Flare>()
    /**
     * A plane still in the air over a trip nobody is watching any more: tap another trip (or nothing) mid-flight and
     * it finishes its leg and lands, on its own, while the light starts on the next journey (as on the web).
     */
    var landing: Flight? = null
        private set
    /** The flight under way this frame, ready to be handed over as a landing. */
    private var inFlight: Flight? = null

    // The name card: one trip at a time, faded out before the next fades in.
    var cardTripId: String? = null
        private set
    var cardOpacity = 0f
        private set

    /** Critically damped step toward a target; the new velocity lands in [easeV]. */
    private var easeV = 0.0
    private fun ease(value: Double, velocity: Double, target: Double, stiffness: Double, dt: Double): Double {
        val damping = 2 * sqrt(stiffness)
        val accel = -stiffness * (value - target) - damping * velocity
        easeV = velocity + accel * dt
        return value + easeV * dt
    }

    fun standing(id: String): Float = if (recedeId != null && id != recedeId) 1 - focus else 1f

    fun drag(dxDp: Float, dyDp: Float) {
        // Slower when zoomed in, so it stays controllable.
        rotation += dxDp * 0.25 / scale
        tilt = (tilt + dyDp * 0.25 / scale).coerceIn(-60.0, 60.0)
    }

    fun pinch(ratio: Float) {
        targetScale = (targetScale * ratio).coerceIn(1.0, MAX_ZOOM)
    }

    fun fling(vxDp: Float, vyDp: Float) {
        flingRot = (vxDp * 0.25 / scale).coerceIn(-240.0, 240.0)
        flingTilt = (vyDp * 0.25 / scale).coerceIn(-120.0, 120.0)
    }

    fun stopFling() {
        flingRot = 0.0
        flingTilt = 0.0
    }

    /** A tap at [hit]; off the globe or near no trip clears the selection, a second tap toggles. */
    fun tap(hit: LonLat?, trips: List<TourTrip>) {
        if (hit == null) {
            selectedId = null
            return
        }
        var best: TourTrip? = null
        var bestD = 6 / scale
        for (t in trips) {
            var d = Double.MAX_VALUE
            for (p in t.hitPoints) d = min(d, angle(hit, p))
            if (d < bestD) {
                bestD = d
                best = t
            }
        }
        selectedId = if (best == null || selectedId == best.id) null else best.id
    }

    fun step(nowMs: Double, dt: Double, trips: List<TourTrip>) {
        // The first overview runs its full length from the first frame.
        if (now == 0.0) phaseStart = nowMs
        now = nowMs
        // Set again below while the camera is heading for a trip.
        aimId = null
        settled = false
        arrived = false
        this.dt = dt
        val idle = !dragging && now - lastInteract > IDLE_MS

        if (!dragging && (flingRot != 0.0 || flingTilt != 0.0)) {
            rotation += flingRot * dt
            tilt = (tilt + flingTilt * dt).coerceIn(-60.0, 60.0)
            val decay = exp(-4.5 * dt)
            flingRot *= decay
            flingTilt *= decay
            if (abs(flingRot) < 0.05 && abs(flingTilt) < 0.05) stopFling()
        }

        // A tap counts as watching, not as interrupting.
        if (!idle && selectedId == null) {
            phaseStart = now
            tourPhase = 0
        } else if (trips.isNotEmpty()) {
            val dur = if (tourPhase == 0) OVERVIEW_MS else FOCUS_MS
            val tapped = selectedId?.let { id -> trips.indexOfFirst { it.id == id } } ?: -1
            if (tapped >= 0) {
                if (tourPhase != 1 || lastFocusId != selectedId) {
                    tourPhase = 1
                    tourIdx = tapped
                    lastFocusId = selectedId
                    glowDist = 0.0; tailDist = 0.0
                    glowRuns = 0
                    holdUntil = 0.0
                    phaseStart = now
                } else if (glowRuns >= glowRunsNeeded || now - phaseStart > dur * 5) {
                    // Its journey has been shown: let go and pull back out.
                    selectedId = null
                    tourPhase = 0
                    phaseStart = now
                }
            } else if (now - phaseStart > dur) {
                if (tourPhase == 0) {
                    tourPhase = 1
                    // A fresh shuffle each round, never opening with the trip it just closed with.
                    if (tourQueue.isEmpty()) {
                        val ids = trips.map { it.id }.shuffled().toMutableList()
                        if (ids.size > 1 && ids[0] == lastFocusId) ids[0] = ids[1].also { ids[1] = ids[0] }
                        tourQueue.addAll(ids)
                    }
                    val nextId = tourQueue.removeFirst()
                    tourIdx = trips.indexOfFirst { it.id == nextId }.coerceAtLeast(0)
                    lastFocusId = trips[tourIdx].id
                    selectedId = null
                    glowDist = 0.0; tailDist = 0.0
                    glowRuns = 0
                    holdUntil = 0.0
                    phaseStart = now
                } else if (glowRuns >= glowRunsNeeded || now - phaseStart > dur * 5) {
                    // Held until the light has run the whole route, with a ceiling.
                    tourPhase = 0
                    phaseStart = now
                }
            }

            if (tourPhase == 0) {
                // Overview: a pendulum sweep across all trips, easing back out.
                var lo = Double.MAX_VALUE
                var hi = -Double.MAX_VALUE
                for (t in trips) {
                    lo = min(lo, t.anchor.first)
                    hi = max(hi, t.anchor.first)
                }
                val centerLng = -rotation
                if (centerLng <= lo - 35) sweepDir = 1 else if (centerLng >= hi + 35) sweepDir = -1
                if (!dragging) rotation -= SWEEP * sweepDir * dt * 60
                targetScale = 1.0
                scale = ease(scale, scaleV, targetScale, 5.2, dt).also { scaleV = easeV }
                tilt = ease(tilt, tiltV, 0.0, 5.2, dt).also { tiltV = easeV }
            } else {
                // Focus: the middle of the whole trip, a zoom from how far it reaches.
                val trip = trips[min(tourIdx, trips.size - 1)]
                // Close up: the trip on the ground, not the flight from home, about half the screen across.
                val mid = if (closeUp) trip.groundCentre else trip.centre
                val zoom = if (closeUp) {
                    max(1.5, min(9.0, 0.62 / sin((trip.groundSpread + 0.8) * PI / 180)))
                } else max(1.5, min(3.4, 46 / (trip.spread + 9)))
                // The finger is in charge while it is down.
                if (!dragging) {
                    // Room for the card beside the route (not close up: there the photos stand around it).
                    val shift = if (closeUp || cardTripId != trip.id) 0.0 else cardTurn
                    val shortest = ((-(mid.first + shift) - rotation + 540) % 360 + 360) % 360 - 180
                    rotation = ease(rotation, rotV, rotation + shortest, 2.4, dt).also { rotV = easeV }
                    // A touch above centre: the fade eats the lower third. Close up the trip stands in the middle of
                    // what shows between the top row and the cards, its photos around it.
                    val lift = if (closeUp) 3 / zoom else -3.0
                    tilt = ease(tilt, tiltV, mid.second - CENTER_LAT + lift, 5.2, dt).also { tiltV = easeV }
                    aimId = trip.id
                    aimLon = mid.first
                    aimLat = mid.second + lift
                    aimScale = zoom
                    val tiltOff = abs(tilt - (mid.second - CENTER_LAT + lift))
                    settled = abs(shortest) < 1.5 && tiltOff < 1.5 && abs(scale - zoom) < zoom * 0.04
                    arrived = abs(shortest) < 4 && tiltOff < 4 && abs(scale - zoom) < zoom * 0.1
                }
                targetScale = zoom
                scale = ease(scale, scaleV, targetScale, 5.2, dt).also { scaleV = easeV }
            }
        }
        // Pinching sets the target directly; catch up quickly, the finger leads.
        if (!idle || trips.isEmpty()) scale = ease(scale, scaleV, targetScale, 26.0, dt).also { scaleV = easeV }

        val activeId = selectedId ?: if (idle && tourPhase == 1) trips.getOrNull(min(tourIdx, trips.size - 1))?.id else null
        active = activeId?.let { id -> trips.firstOrNull { it.id == id } }

        // The rest step back, eased, and come back the same way.
        if (activeId != null) recedeId = activeId
        focus += ((if (activeId != null) 1f else 0f) - focus) * (1 - 0.004.pow(dt)).toFloat()
        if (focus < 0.002f) recedeId = null

        stepGlow(activeId, dt)
        landing?.let { l ->
            l.f = min(1.0, l.f + l.rate * dt)
            if (l.f >= 1.0) landing = null
        }
        stepStops(trips, activeId, dt)
        stepCard(activeId, dt)
    }

    private val scratch = DoubleArray(5)

    private fun stepGlow(activeId: String?, dt: Double) {
        // Every highlight starts its trip over.
        if (activeId != glowTripId) {
            // Whatever was in the air keeps flying, on its own, to the airport it was heading for.
            inFlight?.let { landing = it }
            inFlight = null
            glowDist = 0.0; tailDist = 0.0
            glowRuns = 0
            holdUntil = 0.0
            holdPoint = null
            // Every dot gets to answer again: a journey starting over has reached none of them yet.
            flares.clear()
            glowTripId = activeId
            planeAngle = Float.NaN
        }
        val wasFlying = inFlight
        inFlight = null
        val act = active ?: return
        if (act.legs.isNotEmpty() && act.total > RIBBON_MIN_DEG) {
            val total = act.total
            val trail = trailOf(act)
            // A pace with a floor and a ceiling, in degrees per 60 Hz frame.
            val speed = min(0.14, max(0.07, total / (7 * 60)))
            glowRunsNeeded = act.runsNeeded
            if (glowRuns < glowRunsNeeded && now >= holdUntil) {
                // Away from a stop and up to speed, then off it again at the next.
                val legF = if (act.at(glowDist, scratch)) scratch[3] else 0.5
                val pace = if (glowDist >= total) 1.5 else 0.28 + 0.72 * max(0.0, sin(PI * legF)).pow(0.55)
                val before = glowDist
                glowDist += speed * pace * (dt * 60)
                for (arrival in act.arrivals) {
                    if (before < arrival.at && glowDist >= arrival.at) {
                        glowDist = arrival.at
                        holdUntil = now + arrival.ms
                        holdPoint = if (act.at(arrival.at, scratch)) scratch[0] to scratch[1] else null
                        break
                    }
                }
                // The last stop is an arrival too.
                if (before < total && glowDist > total) {
                    glowDist = total
                    holdUntil = now + if (act.legs.last() is FlightLeg) AIR_ARRIVAL_MS else END_MS
                    holdPoint = if (act.at(total, scratch)) scratch[0] to scratch[1] else null
                }
                if (glowDist > total + trail + PAUSE_DEG) {
                    if (glowRuns + 1 < glowRunsNeeded) {
                        glowDist = 0.0; tailDist = 0.0
                        flares.clear()
                    }
                    glowRuns += 1
                }
            }
            if (now >= holdUntil) holdPoint = null
            // The flight under way, ready to be handed over if the globe looks at something else next.
            if (glowDist <= total && act.at(glowDist, scratch) && scratch[2] > 0.5) {
                val leg = act.legs[scratch[4].toInt()] as FlightLeg
                if (leg.len > 0) inFlight = (wasFlying?.takeIf { it.leg === leg } ?: Flight(leg)).also {
                    it.f = scratch[3]
                    it.rate = speed * 60 / leg.len
                }
            }
            tailDist = TailRule.next(tailDist, glowDist, trail, waiting = now < holdUntil || glowRuns >= glowRunsNeeded, sweep = max(speed * 1.5, trail / 40.0) * (dt * 60))
        } else {
            // A city trip has no route to run: its rings play for a while instead.
            glowRunsNeeded = 2
            if (now - phaseStart > 5400) glowRuns = glowRunsNeeded
        }
    }

    fun trailOf(act: TourTrip): Double = min(6.0, act.total * 0.22)

    /**
     * The rings of the dot at [lon], [lat] this frame, as on the web: how far into its ring it is (0 to 1), or -1 for
     * none. It rings once when the light reaches it (after a landing a beat later), and keeps ringing while the light
     * stands still there; once the light moves on the ring under way finishes and that is the last.
     */
    fun flare(lon: Double, lat: Double): Float {
        val f = flares.getOrPut(flareKey(lon, lat)) { Flare(lon, lat) }
        if (f.frame == now) return f.shown
        f.frame = now
        f.shown = stepFlare(f, lon, lat)
        return f.shown
    }

    private fun stepFlare(f: Flare, lon: Double, lat: Double): Float {
        if (f.ring.isNaN()) {
            // Reached along the journey, by a light you can see.
            val act = active
            val mark = if (headSeen && act != null) act.distOf(lon, lat) else Double.NaN
            if (mark.isNaN() || glowDist < mark) return -1f
            // Landed, but not greeted yet: the ring waits a beat.
            if (act!!.airMarks.any { abs(it - mark) < 0.35 }) {
                if (f.wait.isNaN()) {
                    f.wait = now + FLARE_DELAY_MS
                    return -1f
                }
                if (now < f.wait) return -1f
            }
            f.ring = 0f
        }
        val holding = holdsAt(f)
        if (f.ring < 0f) {
            // Done, but the light has since come to a stop here (an arc passes near a city before it lands there).
            if (holding && now < holdUntil) f.ring = 0f else return -1f
        }
        f.ring += (dt / RING_S).toFloat()
        if (f.ring >= 1f) f.ring = if (holding) f.ring - 1f else -1f
        return f.ring
    }

    /**
     * Whether the light stands still at dot [f]: within 0.6 degrees of where it waits, and the nearest dot there.
     * Leaving Catania, Taormina and Noto both lay within reach and rang together, while the plane is at one place.
     */
    private fun holdsAt(f: Flare): Boolean {
        val hold = holdPoint ?: return false
        val d = angle(hold, f.lon to f.lat)
        if (d >= 0.6) return false
        return flares.values.none { it !== f && angle(hold, it.lon to it.lat) < d - 0.05 }
    }

    private fun stepStops(trips: List<TourTrip>, activeId: String?, dt: Double) {
        for (t in trips) {
            if (t.trip.stopDots.isEmpty()) continue
            val want = if (t.id == activeId) 1f else 0f
            val cur = stopReveal[t.id] ?: 0f
            if (cur == want) continue
            // Quicker to appear than to leave.
            val k = (1 - (if (want > cur) 0.03 else 0.12).pow(dt)).toFloat()
            var next = cur + (want - cur) * k
            if (want == 0f && next < 0.005f) next = 0f
            stopReveal[t.id] = next
        }
    }

    /** The card's dot this frame, set by Globe.kt: on the near side, and where on screen. */
    var cardVisible = false
    var cardX = 0f
    var cardY = 0f
    /** The side the trip's own lines leave free (-1 left, 1 right, 0 no clear answer), set by Globe.kt until the card shows. */
    var cardPref = 0
    /**
     * How far (degrees) the camera turns past the trip's own middle so its route stands in the middle of the screen and
     * its card still fits beside it, set by Globe.kt ([CardSide.shift]): a card on the right no longer runs into the
     * edge and the account button (Mark). [radiusPx] is the globe's radius on screen, to get those degrees from pixels.
     */
    var cardTurn = 0.0
    /** The width (px) the name card wants for its name on one line. */
    var cardWish = 0f
    var radiusPx = 0f
    /**
     * Where the camera is heading for the trip on show ([aimId]): centre and zoom before the card's own shift, so
     * Globe.kt can choose the card's side by how the trip will lie once it is there, not halfway through the turn.
     * [settled]: the camera has arrived.
     */
    var aimId: String? = null
    /** The name card's size on screen (px), as last laid out; 0 before it has been. */
    var cardW = 0f
    var cardH = 0f
    /** The side the card took (-1 left, 1 right, 0 not yet), set by Globe.kt. */
    var cardSide = 0
    /** How far the trip's route reaches left ([spanLo], negative) and right of the card's dot once the camera is there (px). */
    var spanLo = 0f
    var spanHi = 0f
    var aimLon = 0.0
    var aimLat = 0.0
    var aimScale = 1.0
    var settled = false
    /** Near enough to [settled] for the card to come: it no longer opens while the globe is still turning (Mark). */
    var arrived = false

    private fun stepCard(activeId: String?, dt: Double) {
        if (activeId != cardTripId) {
            // Fold the old card away first; the new one opens once it is gone.
            cardOpacity += (0f - cardOpacity) * perFrame(0.13, dt)
            if (cardOpacity < 0.03f) {
                cardTripId = activeId
                cardOpacity = 0f
                cardPref = 0
                cardTurn = 0.0
                cardSide = 0
                spanLo = 0f
                spanHi = 0f
            }
        } else if (cardTripId != null) {
            // Only once the camera is (nearly) there: a card opening mid-turn stood over the top row (Mark).
            val target = if (cardVisible && (aimId != cardTripId || arrived)) 1f else 0f
            // Eases in slower than it fades out: appearing was a pop.
            cardOpacity += (target - cardOpacity) * perFrame(if (target > cardOpacity) 0.055 else 0.13, dt)
        }
    }

    /** A per-frame lerp factor from the web's 60 Hz loop, made frame-rate independent. */
    private fun perFrame(k: Double, dt: Double): Float = (1 - (1 - k).pow(dt * 60)).toFloat()
}

/** Which side of its dot the name card goes, so it hides as little as possible of the trip's own lines. */
internal object CardSide {
    /**
     * [runs] are the trip's lines on screen (flight bows, route), each a flat x, y list. The card is a [reach] wide
     * and 2 * [halfH] tall box that starts [gap] from the dot ([dx], [dy]) on one side; the side with less line
     * under that box wins (-1 left, 1 right). 0 when nothing is near or the two are about equal: the caller's own
     * rule decides then.
     */
    fun pick(runs: List<FloatArray>, dx: Float, dy: Float, gap: Float, reach: Float, halfH: Float): Int {
        val step = max(1f, reach / 60f)
        var left = 0f
        var right = 0f
        for (run in runs) {
            var i = 2
            while (i + 1 < run.size) {
                val x0 = run[i - 2]
                val y0 = run[i - 1]
                val x1 = run[i]
                val y1 = run[i + 1]
                val n = max(1, kotlin.math.ceil(hypot(x1 - x0, y1 - y0) / step).toInt())
                val piece = hypot(x1 - x0, y1 - y0) / n
                for (k in 0 until n) {
                    val t = (k + 0.5f) / n
                    val x = (x0 + (x1 - x0) * t) - dx
                    val y = (y0 + (y1 - y0) * t) - dy
                    if (abs(y) > halfH) continue
                    if (x >= gap && x <= gap + reach) right += piece
                    else if (-x >= gap && -x <= gap + reach) left += piece
                }
                i += 2
            }
        }
        // About equal (or both clear): not worth moving the card for.
        if (abs(left - right) <= reach * 0.05f) return 0
        return if (left < right) -1 else 1
    }

    /**
     * How far (px, + to the left) a trip moves over so its route stands in the middle of the screen, or as near to it as
     * the card beside it lets it: the card may go out to the margin (Mark). With no room for both, the two share the
     * middle. The dot stands [dotOff] from the middle; the route ([lo] to [hi]) and the card ([cardLo] to [cardHi]) are
     * measured from the dot; [half] is how far from the middle anything may stand.
     */
    fun shift(dotOff: Float, lo: Float, hi: Float, cardLo: Float, cardHi: Float, half: Float): Float {
        val from = dotOff + min(lo, cardLo)
        val to = dotOff + max(hi, cardHi)
        val least = to - half
        val most = from + half
        return if (least <= most) (dotOff + (lo + hi) / 2f).coerceIn(least, most) else (from + to) / 2f
    }

    /**
     * That [shift] as degrees the globe turns. The dot lies on latitude [lat], [dotOff] px from the middle of a globe
     * [radius] px big, so how far a degree moves it depends on where it stands.
     */
    fun turn(dotOff: Float, shift: Float, lat: Double, radius: Double): Double {
        val reach = radius * max(0.2, kotlin.math.cos(Math.toRadians(lat)))
        fun at(px: Float) = Math.toDegrees(kotlin.math.asin((px / reach).coerceIn(-0.85, 0.85)))
        return at(dotOff) - at(dotOff - shift)
    }
}

/** How the light's tail follows its head (see GlobeMotion.tailDist). */
internal object TailRule {
    /**
     * Waiting at a stop (or done): the tail runs on into the head by [sweep] a frame, quickly enough to be in before
     * the head leaves. On the move: never more than [trail] behind the head, and never ahead of it, so leaving a stop
     * the tail grows out of it instead of jumping back.
     */
    fun next(tail: Double, head: Double, trail: Double, waiting: Boolean, sweep: Double): Double =
        if (waiting) kotlin.math.min(head, tail + sweep) else kotlin.math.min(head, kotlin.math.max(tail, head - trail))
}
