import SwiftUI
import UIKit

/*
 * The globe's tour, ported from Android's GlobeTour.kt and Globe.kt (after the web's GlobeBackdrop): a wide
 * overview sweeping across the trips, then one trip framed while its journey is travelled. Along the ground a
 * head of light with a fading ribbon; along a flight a grey contrail and a small plane flying the bow and
 * landing; a city trip gets breathing rings. The rest of the trips step back, the stops of the trip on show pop
 * in one after another, and its name card unfolds from its dot. One engine for every globe (the homepage and
 * the login page), and everything that does not move is worked out once, not every frame.
 */

private let centerLat = 38.0
private let maxZoom: CGFloat = 12
private let idleSeconds = 1.4
private let overviewSeconds = 6.0
private let focusSeconds = 6.5
/// Gentle idle sweep, degrees per 60 Hz frame as on the web.
private let sweep = 0.02
private let airArrival = 2.7
private let takeoff = 0.8
private let layover = 0.45
private let endHold = 1.5
/// A beat between wheels-down and the dot's first ring, so the ring reads as the place greeting the plane rather
/// than as part of the landing. Only landings get it: on the ground a place answers the moment the light arrives.
private let flareDelay = 0.42
/// How long one ring out of a dot lasts; two fit in the stand after a landing.
private let ringSeconds = 0.95
/// Shorter than this a journey is a city trip: rings instead of a light.
private let ribbonMinDeg = 1.2
private let pauseDeg = 1.2
private let legJoinDeg = 0.8
/// Within this of where a journey starts or stops (about 120 km, as on the server), a planned flight lands or leaves there.
private let endFlightDeg = 1.08
private let flyGapDeg = 3.5

/// The server's order, with a planned flight it left out put at the end it belongs to, as the server does now too:
/// one that leaves where the journey stops on the ground is the way home, one that lands where it starts on the ground
/// the way out. A recording switched off at the gate had no flight home, so the plane never flew back.
func withEndFlights(_ journey: [Trip.JourneyPart], _ flights: [[LonLat]]) -> [Trip.JourneyPart] {
    guard let head = journey.first, let tail = journey.last, let first = head.points.first, let last = tail.points.last else { return journey }
    let known = journey.filter { $0.flight && $0.points.count >= 2 }
    var before: [Trip.JourneyPart] = [], after: [Trip.JourneyPart] = []
    for f in flights where f.count >= 2 {
        if known.contains(where: { Geo.angle($0.points[0], f[0]) < 0.1 && Geo.angle($0.points[$0.points.count - 1], f[f.count - 1]) < 0.1 }) { continue }
        // A flight between the two ends (recorded from arrival, driven home) goes to the end it is nearest.
        let toEnd = tail.flight ? .infinity : Geo.angle(f[0], last)
        let toStart = head.flight ? .infinity : Geo.angle(f[f.count - 1], first)
        if toEnd < endFlightDeg && toEnd <= toStart { after.append(Trip.JourneyPart(flight: true, points: f)) }
        else if toStart < endFlightDeg { before.append(Trip.JourneyPart(flight: true, points: f)) }
    }
    return before + journey + after
}

// MARK: Journey

enum JourneyLeg {
    case ground(pts: [LonLat], cum: [Double], len: Double)
    case flight(a: LonLat, b: LonLat, len: Double, layoverAfter: Bool)

    var len: Double {
        switch self {
        case .ground(_, _, let l): l
        case .flight(_, _, let l, _): l
        }
    }
    var start: LonLat {
        switch self {
        case .ground(let p, _, _): p[0]
        case .flight(let a, _, _, _): a
        }
    }
    var end: LonLat {
        switch self {
        case .ground(let p, _, _): p[p.count - 1]
        case .flight(_, let b, _, _): b
        }
    }
    var isFlight: Bool { if case .flight = self { true } else { false } }

    static func ground(_ pts: [LonLat]) -> JourneyLeg {
        var cum = [0.0]
        for i in pts.indices.dropFirst() { cum.append(cum[i - 1] + Geo.angle(pts[i - 1], pts[i])) }
        return .ground(pts: pts, cum: cum, len: cum.last ?? 0)
    }
}

/// A point on the great circle from a to b, f of the way along.
func slerp(_ a: LonLat, _ b: LonLat, _ f: Double) -> LonLat {
    let r = Geo.rad
    let x1 = cos(a.lat * r) * cos(a.lon * r), y1 = cos(a.lat * r) * sin(a.lon * r), z1 = sin(a.lat * r)
    let x2 = cos(b.lat * r) * cos(b.lon * r), y2 = cos(b.lat * r) * sin(b.lon * r), z2 = sin(b.lat * r)
    let omega = acos(min(1, max(-1, x1 * x2 + y1 * y2 + z1 * z2)))
    if omega < 1e-9 { return a }
    let s1 = sin((1 - f) * omega) / sin(omega), s2 = sin(f * omega) / sin(omega)
    let x = s1 * x1 + s2 * x2, y = s1 * y1 + s2 * y2, z = s1 * z1 + s2 * z2
    return LonLat(atan2(y, x) / r, atan2(z, (x * x + y * y).squareRoot()) / r)
}

/// How high a flight's bow is at t of the way: higher for a longer flight.
func bowLift(_ span: Double, _ t: Double) -> Double { min(0.22, span / 180 * 0.9) * sin(.pi * t) }

/// How much of a flight bow shows at a point `k` times as far from the globe's middle as the ground, with `near` the way it
/// faces (1 straight at us, 0 on the horizon, below 0 past it). The higher the bow, the further past the horizon the globe
/// gets in front of it, but never further than a short way: a bow hanging in the sky all along the rim is no flight any more.
func bowShow(near: Double, k: Double) -> Double {
    // Well before the globe really covers it, so coming down to land past the horizon is a slow fade as well.
    let gone = -0.18 * min(1, (k - 1) / 0.1)
    let t = min(1, max(0, (near - gone) / 0.36))
    return t * t * (3 - 2 * t)
}

/// In how many steps a bow fades.
let bowLevels = 10

/// The dashes of a bow that goes over the horizon (2 long, 5 apart, as the dashed line of the others), laid out one by one
/// from where the flight leaves and sorted by how much of each shows: index 1 is hardly there, `bowLevels` is whole.
func fadingDashes(_ points: [(CGPoint, Double)]) -> [Path] {
    var out = [Path](repeating: Path(), count: bowLevels + 1)
    var gone: CGFloat = 0, next: CGFloat = 0
    for i in 1..<max(1, points.count) {
        let (a, showA) = points[i - 1], (b, showB) = points[i]
        let len = hypot(b.x - a.x, b.y - a.y)
        guard len > 0 else { continue }
        let ux = (b.x - a.x) / len, uy = (b.y - a.y) / len
        while next < gone + len {
            let d = next - gone
            let level = Int((showA + (showB - showA) * Double(d / len)) * Double(bowLevels) + 0.5)
            if level > 0 {
                let from = CGPoint(x: a.x + ux * d, y: a.y + uy * d)
                out[level].move(to: from)
                out[level].addLine(to: CGPoint(x: from.x + ux * 2, y: from.y + uy * 2))
            }
            next += 7
        }
        gone += len
    }
    return out
}

/// A trip as the tour sees it: where to look, how far in, and its journey in order.
final class TourTrip {
    let trip: Trip
    var id: String { trip.id }
    let segments: [[LonLat]]
    let flights: [[LonLat]]
    let anchor: LonLat
    let hitPoints: [LonLat]
    let centre: LonLat
    let spread: Double
    /// The same for the trip on the ground only, without the flights there and back (a close look).
    let groundCentre: LonLat
    let groundSpread: Double
    let legs: [JourneyLeg]
    let total: Double
    let arrivals: [(at: Double, seconds: Double)]
    /// How far into the journey the places flown into sit (the last stop too, when a flight ends there).
    let airMarks: [Double]
    /// Points along the journey as unit vectors with how far into it each lies (x, y, z, distance), so a dot can be
    /// asked whether the light has reached it: along the journey, not across the map, or a city a flight merely
    /// passes over would ring before the plane got there (web: journeyMarks).
    private let marks: [Double]
    let runsNeeded: Int

    init(_ trip: Trip) {
        self.trip = trip
        // A server trip without a recorded route has no path, as on the web; demo trips only have `route`.
        if trip.remoteId != nil { segments = trip.segments }
        else if !trip.segments.isEmpty { segments = trip.segments }
        else if trip.route.count >= 2 { segments = [trip.route] }
        else { segments = [] }
        flights = trip.flights.map { [$0.from, $0.to] }
        // Where the trip begins: never the home airport the track happened to start at (the phone already on at
        // Schiphol put the Afrika trip's name there).
        anchor = trip.marker ?? trip.route.first { !HomeAirports.contains($0) } ?? trip.stops.first?.at ?? trip.route.first ?? Demo.homeAirport
        var hits = [anchor]
        for s in segments { hits += s }
        hits += trip.stopDots
        for f in flights { for p in [f[0], f[f.count - 1]] where !HomeAirports.contains(p) { hits.append(p) } }
        hitPoints = hits

        let home = anchor
        func middle(_ points: [LonLat]) -> (LonLat, Double) {
            if points.isEmpty { return (home, 0) }
            var x = 0.0, y = 0.0, z = 0.0
            for p in points {
                x += cos(p.lat * Geo.rad) * cos(p.lon * Geo.rad); y += cos(p.lat * Geo.rad) * sin(p.lon * Geo.rad); z += sin(p.lat * Geo.rad)
            }
            let c = LonLat(atan2(y, x) / Geo.rad, atan2(z, (x * x + y * y).squareRoot()) / Geo.rad)
            return (c, points.map { Geo.angle(c, $0) }.max() ?? 0)
        }
        let everything = middle(segments.flatMap { $0 } + flights.flatMap { $0 })
        centre = everything.0
        spread = everything.1
        let groundPoints = segments.flatMap { $0 }
        let ground = groundPoints.count >= 2 ? middle(groundPoints) : everything
        groundCentre = ground.0
        groundSpread = ground.1

        var chain: [JourneyLeg] = []
        if !trip.journey.isEmpty {
            // The order the server walked the trip in is taken as it is, as on the web: it knows, and guessing from
            // matching ends goes wrong when a recording starts at the airport (the Afrikatrip flew to Morocco first).
            var ordered: [JourneyLeg] = []
            for part in withEndFlights(trip.journey, flights) {
                let pts = part.points
                if part.flight {
                    // Each hop on its own: a layover is a place the plane touches down, not one it flies over.
                    for i in pts.indices.dropFirst() { ordered.append(.flight(a: pts[i - 1], b: pts[i], len: Geo.angle(pts[i - 1], pts[i]), layoverAfter: i < pts.count - 1)) }
                } else if pts.count >= 2 {
                    ordered.append(.ground(pts))
                }
            }
            chain = TourTrip.stitch(ordered)
        } else {
            // Path and flights chained by matching ends; the first leg is the one nothing ends at.
            var all: [JourneyLeg] = []
            for seg in segments where seg.count >= 2 { all.append(.ground(seg)) }
            for f in flights { for i in f.indices.dropFirst() { all.append(.flight(a: f[i - 1], b: f[i], len: Geo.angle(f[i - 1], f[i]), layoverAfter: i < f.count - 1)) } }
            if all.count <= 1 {
                chain = all
            } else {
                var rest = all
                // A trip there and back has no leg that nothing ends at: then it starts with the leg that leaves
                // nearest home (the way out), never with the way back (as on Android).
                let home = HomeAirports.points
                func fromHome(_ i: Int) -> Double { home.map { Geo.angle(rest[i].start, $0) }.min() ?? 0 }
                var first = rest.indices.first { i in rest.indices.allSatisfy { o in o == i || Geo.angle(rest[o].end, rest[i].start) > legJoinDeg } }
                    ?? rest.indices.min { fromHome($0) < fromHome($1) } ?? 0
                if first >= rest.count { first = 0 }
                chain = [rest.remove(at: first)]
                while !rest.isEmpty {
                    let tail = chain[chain.count - 1].end
                    var best = 0, bestD = Double.greatestFiniteMagnitude
                    for (i, l) in rest.enumerated() {
                        let d = Geo.angle(tail, l.start)
                        if d < bestD { bestD = d; best = i }
                    }
                    chain.append(rest.remove(at: best))
                }
                chain = TourTrip.stitch(chain)
            }
        }
        legs = chain
        total = chain.reduce(0) { $0 + $1.len }

        // Where the light waits between legs: a landing, a layover, a take-off.
        var out: [(Double, Double)] = []
        var air: [Double] = []
        if chain.last?.isFlight ?? false { air.append(total) }
        var walked = 0.0
        var carriedAir = false
        if chain.count > 1 {
            for i in 0..<(chain.count - 1) {
                walked += chain[i].len
                if chain[i + 1].len <= 0.25 {
                    if case .flight(_, _, _, let lay) = chain[i], !lay { carriedAir = true }
                    continue
                }
                var isLayover = false
                if case .flight(_, _, _, let lay) = chain[i] { isLayover = lay }
                let byAir = (chain[i].isFlight && !isLayover) || carriedAir
                carriedAir = false
                if byAir { air.append(walked) }
                let takingOff = chain[i + 1].isFlight
                let seconds = isLayover ? layover : byAir ? airArrival : takingOff ? takeoff : 0
                if seconds > 0 { out.append((walked, seconds)) }
            }
        }
        arrivals = out.map { (at: $0.0, seconds: $0.1) }
        airMarks = air

        var m: [Double] = []
        func mark(_ p: LonLat, _ d: Double) {
            let la = p.lat * Geo.rad, lo = p.lon * Geo.rad
            m += [cos(la) * cos(lo), cos(la) * sin(lo), sin(la), d]
        }
        var run = 0.0
        for leg in chain {
            switch leg {
            case .ground(let pts, let cum, let len):
                // A recorded route can be hundreds of points; one in every few is plenty to place a dot along it.
                let step = max(1, (pts.count + 119) / 120)
                for i in stride(from: 0, to: pts.count, by: step) { mark(pts[i], run + cum[i]) }
                mark(pts[pts.count - 1], run + len)
            case .flight(let a, let b, let len, _):
                mark(a, run)
                mark(b, run + len)
            }
            run += leg.len
        }
        marks = m
        runsNeeded = (chain.contains { $0.isFlight } || out.count >= 2 || total > 40) ? 1 : 2
    }

    /// Closes the gaps between legs so the light never jumps; a wide one was flown.
    private static func stitch(_ legs: [JourneyLeg]) -> [JourneyLeg] {
        var stitched: [JourneyLeg] = []
        for leg in legs {
            if let prev = stitched.last {
                let gap = Geo.angle(prev.end, leg.start)
                if gap > flyGapDeg { stitched.append(.flight(a: prev.end, b: leg.start, len: gap, layoverAfter: false)) }
                else if gap > 0.05 { stitched.append(.ground([prev.end, leg.start])) }
            }
            stitched.append(leg)
        }
        return stitched
    }

    /// How far into the journey a dot at lon, lat sits, or nil when it is not on it. The earliest point that comes
    /// near it, not the nearest: a flight leaving a city curves back over it, and that later point would have the ring
    /// come long after the plane had left. Near is within 0.6 degrees, or a little further than the journey ever comes
    /// (up to 1.2) for a dot off the route. Not 1.2 for all: Agrigento counted as reached when the plane landed at
    /// Palermo, and rang at the same moment as Palermo itself.
    func distOf(_ lon: Double, _ lat: Double) -> Double? {
        let la = lat * Geo.rad, lo = lon * Geo.rad
        let x = cos(la) * cos(lo), y = cos(la) * sin(lo), z = sin(la)
        var closest = -2.0
        for i in stride(from: 0, to: marks.count, by: 4) {
            closest = max(closest, marks[i] * x + marks[i + 1] * y + marks[i + 2] * z)
        }
        let closestDeg = acos(min(1, max(-1, closest))) / Geo.rad
        guard closestDeg <= 1.2 else { return nil }
        let near = cos(min(1.2, max(0.6, closestDeg + 0.3)) * Geo.rad)
        var at: Double?
        for i in stride(from: 0, to: marks.count, by: 4) where marks[i] * x + marks[i + 1] * y + marks[i + 2] * z >= near {
            if at == nil || marks[i + 3] < at! { at = marks[i + 3] }
        }
        return at
    }

    struct Head {
        var at: LonLat
        var flying: Bool
        var f: Double
        var leg: Int
    }

    /// Where the head is d degrees into the journey.
    func head(_ d: Double) -> Head? {
        guard !legs.isEmpty else { return nil }
        let want = min(total, max(0, d))
        var acc = 0.0
        for (i, leg) in legs.enumerated() {
            if want > acc + leg.len && i < legs.count - 1 { acc += leg.len; continue }
            let f = leg.len > 0 ? min(1, max(0, (want - acc) / leg.len)) : 0
            switch leg {
            case .ground(let pts, let cum, let len):
                let along = f * len
                var k = 0
                while k < cum.count - 1 && cum[k + 1] < along { k += 1 }
                let a = pts[k], b = k + 1 < pts.count ? pts[k + 1] : a
                let span = (k + 1 < cum.count ? cum[k + 1] : cum[k]) - cum[k]
                let g = span > 0 ? (along - cum[k]) / span : 0
                return Head(at: LonLat(a.lon + (b.lon - a.lon) * g, a.lat + (b.lat - a.lat) * g), flying: false, f: f, leg: i)
            case .flight(let a, let b, _, _):
                return Head(at: slerp(a, b, f), flying: true, f: f, leg: i)
            }
        }
        return nil
    }
}

// MARK: Scene

/// Everything about the trips that does not move, worked out once: routes, bows, dots, airports, stops.
final class GlobeScene {
    struct Run { let trip: Trip; let pts: [LonLat]; let dashed: Bool }
    struct Bow { let pts: [LonLat]; let lifts: [Double]; var tripIds: Set<String> }
    struct Place { let at: LonLat; var members: [Trip] }

    let key: String
    let trips: [Trip]
    let tour: [TourTrip]
    let runs: [Run]
    let bows: [Bow]
    let places: [Place]
    let airports: [LonLat]
    /// Per trip, its stops that have no dot of their own, in travel order.
    let freeStops: [String: [LonLat]]
    private var colors: [String: Color] = [:]

    /// What the globe shows of the trips: with the name and the dates in it, or the card kept an old name after Hernoemen.
    static func key(_ trips: [Trip]) -> String {
        trips.map { "\($0.id):\($0.title):\($0.dates):\($0.notStarted):\($0.segments.count):\($0.route.count):\($0.flights.count):\($0.stops.count):\($0.stopPoints.count):\($0.journey.count):\($0.marker.map { "\($0.lon),\($0.lat)" } ?? "")" }.joined(separator: ",")
    }

    init(trips: [Trip]) {
        key = GlobeScene.key(trips)
        self.trips = trips
        tour = trips.map(TourTrip.init).filter { !$0.segments.isEmpty || !$0.flights.isEmpty }

        var runs: [Run] = []
        var rawBows: [(LonLat, LonLat, String)] = []
        var rawAirports: [LonLat] = []
        for trip in trips {
            let pieces = trip.pieces
            for run in pieces.runs { runs.append(Run(trip: trip, pts: GlobeScene.densify(run), dashed: trip.notStarted)) }
            // Ground nobody recorded: straight and dotted, so the line still runs from end to end.
            for gap in pieces.gaps { runs.append(Run(trip: trip, pts: GlobeScene.densify([gap.0, gap.1]), dashed: true)) }
            for b in pieces.bows { rawBows.append((b.0, b.1, trip.id)) }
            rawAirports += pieces.bows.flatMap { [$0.0, $0.1] }
        }
        self.runs = runs

        // Flights: one bow per route however many trips flew it.
        var bows: [Bow] = []
        var bowIndex: [String: Int] = [:]
        for (a, b, id) in rawBows {
            let key = [a, b].map { "\(Int(($0.lon / 1.2).rounded())),\(Int(($0.lat / 1.2).rounded()))" }.sorted().joined(separator: "|")
            if let i = bowIndex[key] { bows[i].tripIds.insert(id); continue }
            let span = Geo.angle(a, b)
            let pts = Geo.greatCircle(a, b, steps: max(12, Int(span / 1.2)))
            let lifts = pts.indices.map { bowLift(span, Double($0) / Double(max(1, pts.count - 1))) }
            bowIndex[key] = bows.count
            bows.append(Bow(pts: pts, lifts: lifts, tripIds: [id]))
        }
        self.bows = bows

        // Places with a dot: route ends and far flight ends, snapped onto a stop and merged.
        var places: [Place] = []
        func add(_ p: LonLat, _ trip: Trip) {
            if let i = places.firstIndex(where: { Geo.angle($0.at, p) < 0.12 }) {
                if !places[i].members.contains(where: { $0.id == trip.id }) { places[i].members.append(trip) }
            } else {
                places.append(Place(at: p, members: [trip]))
            }
        }
        for trip in trips {
            // A dot placed by hand in the trip's settings stands for the whole trip, as on the web.
            if let marker = trip.marker {
                add(marker, trip)
                continue
            }
            var points: [LonLat] = []
            // A track that starts or ends at one of your home airports does not make that airport a place of the
            // trip: its dots are where the trip itself begins and ends.
            let route = trip.routePieces.joined()
            if let f = route.first(where: { !HomeAirports.contains($0) }) { points.append(f) }
            if let l = route.last(where: { !HomeAirports.contains($0) }) { points.append(l) }
            for f in trip.flights {
                if !HomeAirports.contains(f.from) { points.append(f.from) }
                if !HomeAirports.contains(f.to) { points.append(f.to) }
            }
            for p in points {
                let snapped = trip.stopDots.filter { Geo.angle($0, p) < 0.5 }.min { Geo.angle($0, p) < Geo.angle($1, p) } ?? p
                add(snapped, trip)
            }
        }
        // A trip passing through a place another trip ends at joins that dot.
        for trip in trips {
            for p in trip.routePieces.joined() {
                if let i = places.firstIndex(where: { Geo.angle($0.at, p) < 0.12 }), !places[i].members.contains(where: { $0.id == trip.id }) {
                    places[i].members.append(trip)
                }
            }
        }
        self.places = places

        // Airports with no dot of their own nearby: a small grey point.
        let dotted = places.map(\.at) + trips.flatMap(\.stopDots)
        var seen = Set<String>()
        airports = rawAirports.filter { ap in
            let key = "\(Int((ap.lon / 1.2).rounded())),\(Int((ap.lat / 1.2).rounded()))"
            guard seen.insert(key).inserted else { return false }
            return !dotted.contains { Geo.angle($0, ap) < 0.5 }
        }

        var free: [String: [LonLat]] = [:]
        for trip in trips {
            free[trip.id] = trip.stopDots.filter { s in !places.contains { Geo.angle($0.at, s) < 0.12 } }
        }
        freeStops = free
    }

    private static func densify(_ points: [LonLat]) -> [LonLat] {
        guard points.count >= 2 else { return points }
        var out: [LonLat] = []
        for i in 1..<points.count {
            let a = points[i - 1], b = points[i]
            let seg = Geo.greatCircle(a, b, steps: max(2, Int(Geo.angle(a, b) / 1.5)))
            out += i == 1 ? seg : Array(seg.dropFirst())
        }
        return out
    }

    func color(_ trip: Trip, dark: Bool) -> Color {
        let key = trip.id + (dark ? "/d" : "/l")
        if let c = colors[key] { return c }
        let c = Geo.legible(trip.color, dark: dark)
        colors[key] = c
        return c
    }
}

// MARK: Motion

/// A dot's rings as the light reaches it: how far into its ring it is, or -1 once it has had one (nan: not yet).
final class Flare {
    let lon: Double, lat: Double
    var ring = Double.nan
    /// After a landing: when its first ring may start.
    var wait = Double.nan
    /// The frame it was last stepped in, so drawing twice in one frame does not run it twice.
    var frame = -1.0
    var shown = -1.0
    init(lon: Double, lat: Double) { self.lon = lon; self.lat = lat }
}

/// A flight under way: from a to b, f of the way along, rate of it a second.
final class Flight {
    let a: LonLat, b: LonLat, len: Double
    /// Which leg of the trip it is, to tell a flight that goes on from the next one.
    let leg: Int
    var f = 0.0
    var rate = 0.0
    init(a: LonLat, b: LonLat, len: Double, leg: Int) { self.a = a; self.b = b; self.len = len; self.leg = leg }
}

/// A dot's key for its rings: where it is in the world, to about a kilometre, so the turning globe keeps it.
private func flareKey(_ lon: Double, _ lat: Double) -> Int64 {
    (Int64((lon * 100).rounded()) << 32) | (Int64((lat * 100).rounded()) & 0xffffffff)
}

/// Everything that moves on the globe, stepped once per frame.
final class GlobeMotion {
    var lon = 8.0, lat = centerLat, zoom: CGFloat = 1
    private var targetZoom: CGFloat = 1
    private var zoomV = 0.0, latV = 0.0, lonV = 0.0
    private var sweepDir = 1.0
    var touching = false
    private var lastInteract = -1e9
    private var flingLon = 0.0, flingLat = 0.0
    private var now = 0.0
    private(set) var dt = 1.0 / 60

    private var tourPhase = 0
    private var phaseStart = 0.0
    private var tourIdx = 0
    private var lastFocusId: String?
    private var queue: [String] = []
    var selectedId: String?
    /// Test mode: a trip to pick at start, from the launch argument "globeTrip".
    #if DEBUG
    static var testPick: String? = UserDefaults.standard.string(forKey: "globeTrip")
    #else
    static var testPick: String? { get { nil } set {} }
    #endif

    var glowDist = 0.0
    /// Where the light's tail is, behind the head. When the head waits at a stop the tail keeps going and slides into
    /// the stop, fading as it goes, instead of hanging there frozen until the head moves on (Mark). Leaving the stop,
    /// the tail grows out of it again. As Android's TailRule.
    var tailDist = 0.0
    private var glowRuns = 0
    private var glowRunsNeeded = 2
    private var holdUntil = 0.0
    private var glowTripId: String?
    /// The head of the light is on the near side (set by the drawing): only a light you can see makes dots ring.
    var headSeen = false
    /// Where the light stands still right now (a landing, a layover, the end), while it does.
    private var holdPoint: LonLat?
    /// Per dot (flareKey): its rings as the light reaches it.
    private var flares: [Int64: Flare] = [:]
    /// A plane still in the air over a trip nobody is watching any more: tap another trip (or nothing) mid-flight and
    /// it finishes its leg and lands, on its own, while the light starts on the next journey (as on the web).
    private(set) var landing: Flight?
    /// The flight under way this frame, ready to be handed over as a landing.
    private var inFlight: Flight?

    private(set) var active: TourTrip?
    /// 0 = every trip equal, 1 = one shown and the rest stepped back.
    private(set) var focus: Double = 0
    private(set) var recedeId: String?
    var stopReveal: [String: Double] = [:]
    /// The plane's heading in radians, eased; nil on the ground.
    var planeAngle: Double?

    private(set) var cardTripId: String?
    private(set) var cardOpacity: Double = 0
    /// Which side of its dot the card goes (+1 right, -1 left), chosen when it appears.
    var cardSide: CGFloat = 1
    var cardVisible = false
    /// The card's width once it has been laid out, so the side can be checked before it is seen.
    var cardWidth: CGFloat = 0
    /// Kept once the card is plain to see: until then the side follows the trip's lines as the camera settles.
    var cardSideLocked = false
    /// The side the trip's own lines leave free (-1 left, 1 right, 0 no clear answer), set by the view until the card shows.
    var cardPref = 0
    /// The card's height and the width its name wants (pt), as last laid out; 0 before it has been.
    var cardHeight: CGFloat = 0
    var cardNatural: CGFloat = 0
    /// Where the camera goes so the route and its card stand in the middle together, worked out by the view from how
    /// they will lie on screen: a card on the right no longer runs into the edge and the account button (Mark). Nil until
    /// the card has been laid out. [goalKey] is what it was worked out for.
    var goal: (lon: Double, lat: Double)?
    var goalKey = ""
    /// Where the camera is heading for the trip on show ([aimId]): centre and zoom before it makes room for the card, so
    /// the view can choose the card's side by how the trip will lie once it is there, not halfway through the turn.
    var aimId: String?
    var aimLon = 0.0, aimLat = 0.0
    var aimZoom: CGFloat = 1
    /// Near enough for the card to come: it no longer opens while the globe is still turning (Mark).
    var arrived = false

    /// Close up (the guest home, Mark): the trip on the ground, not the flight from home, with the camera in far
    /// enough to see the trip itself. The account home keeps the wider look.
    var closeUp = false

    init(intro: Bool, centerLon: Double = 8) {
        lon = centerLon
        if intro { lon = centerLon - 28 }
    }

    var seconds: Double { now }

    func standing(_ id: String) -> Double { recedeId != nil && id != recedeId ? 1 - focus : 1 }

    func touched() { lastInteract = now }

    func drag(_ dx: CGFloat, _ dy: CGFloat) {
        // A quarter of a degree per point, slower when zoomed in; tilt stays within 60 degrees of the middle.
        lon -= Double(dx) * 0.25 / Double(zoom)
        lat = max(centerLat - 60, min(centerLat + 60, lat + Double(dy) * 0.25 / Double(zoom)))
        lastInteract = now
    }

    func fling(_ vx: CGFloat, _ vy: CGFloat) {
        flingLon = max(-240, min(240, -Double(vx) * 0.25 / Double(zoom)))
        flingLat = max(-120, min(120, Double(vy) * 0.25 / Double(zoom)))
    }

    func stopFling() { flingLon = 0; flingLat = 0 }

    func pinch(to value: CGFloat) {
        targetZoom = min(maxZoom, max(1, value))
        lastInteract = now
    }

    var pinchBase: CGFloat { targetZoom }

    /// A tap on a trip frames it and shows its card; a second tap on it lets go.
    func tap(_ id: String?) {
        selectedId = (id == nil || id == selectedId) ? nil : id
    }

    private var easeV = 0.0
    /// Critically damped step toward a target; the new velocity lands in easeV.
    private func ease(_ value: Double, _ velocity: Double, _ target: Double, _ stiffness: Double) -> Double {
        let damping = 2 * stiffness.squareRoot()
        let accel = -stiffness * (value - target) - damping * velocity
        easeV = velocity + accel * dt
        return value + easeV * dt
    }

    func step(_ date: Date, trips: [TourTrip], tour: Bool) {
        let t = date.timeIntervalSinceReferenceDate
        let first = now == 0
        dt = first ? 1.0 / 60 : min(0.05, max(0.001, t - now))
        now = t
        if first { phaseStart = now }
        // Set again below while the camera is heading for a trip.
        aimId = nil
        arrived = false
        let idle = tour && !touching && now - lastInteract > idleSeconds

        if !touching && (flingLon != 0 || flingLat != 0) {
            lon += flingLon * dt
            lat = max(centerLat - 60, min(centerLat + 60, lat + flingLat * dt))
            let decay = exp(-4.5 * dt)
            flingLon *= decay; flingLat *= decay
            if abs(flingLon) < 0.05 && abs(flingLat) < 0.05 { stopFling() }
        }

        // Test mode only (-dryRun YES -globeTrip Afrika): the trip whose title holds that text is picked at start, as
        // if it was tapped, so its journey can be watched from the beginning (as Android's "globeTrip").
        if let want = GlobeMotion.testPick, Api.dryRun, let pick = trips.first(where: { $0.trip.title.localizedCaseInsensitiveContains(want) }) {
            selectedId = pick.id
            GlobeMotion.testPick = nil
        }
        if (!idle && selectedId == nil) || trips.isEmpty {
            phaseStart = now
            tourPhase = 0
        } else {
            let dur = tourPhase == 0 ? overviewSeconds : focusSeconds
            let tapped = selectedId.flatMap { id in trips.firstIndex { $0.id == id } } ?? -1
            if tapped >= 0 {
                if tourPhase != 1 || lastFocusId != selectedId {
                    tourPhase = 1; tourIdx = tapped; lastFocusId = selectedId
                    glowDist = 0; tailDist = 0; glowRuns = 0; holdUntil = 0; phaseStart = now
                    holdPoint = nil; flares.removeAll()
                } else if glowRuns >= glowRunsNeeded || now - phaseStart > dur * 5 {
                    // Its journey has been shown: let go and pull back out.
                    selectedId = nil; tourPhase = 0; phaseStart = now
                }
            } else if now - phaseStart > dur {
                if tourPhase == 0 {
                    tourPhase = 1
                    // A fresh shuffle each round, never opening with the trip it just closed with.
                    if queue.isEmpty {
                        var ids = trips.map(\.id).shuffled()
                        if ids.count > 1 && ids[0] == lastFocusId { ids.swapAt(0, 1) }
                        queue = ids
                    }
                    let next = queue.removeFirst()
                    tourIdx = max(0, trips.firstIndex { $0.id == next } ?? 0)
                    lastFocusId = trips[tourIdx].id
                    glowDist = 0; tailDist = 0; glowRuns = 0; holdUntil = 0; phaseStart = now
                    holdPoint = nil; flares.removeAll()
                } else if glowRuns >= glowRunsNeeded || now - phaseStart > dur * 5 {
                    // Held until the light has run the whole route, with a ceiling.
                    tourPhase = 0; phaseStart = now
                }
            }

            if tourPhase == 0 {
                // Overview: a pendulum sweep across all trips, easing back out.
                var lo = Double.greatestFiniteMagnitude, hi = -Double.greatestFiniteMagnitude
                for trip in trips { lo = min(lo, trip.anchor.lon); hi = max(hi, trip.anchor.lon) }
                if lon <= lo - 35 { sweepDir = 1 } else if lon >= hi + 35 { sweepDir = -1 }
                if !touching { lon += sweep * sweepDir * dt * 60 }
                targetZoom = 1
                zoom = CGFloat(ease(Double(zoom), zoomV, 1, 5.2)); zoomV = easeV
                lat = ease(lat, latV, centerLat, 5.2); latV = easeV
            } else {
                // Focus: the middle of the whole trip, a zoom from how far it reaches.
                let trip = trips[min(tourIdx, trips.count - 1)]
                let mid = closeUp ? trip.groundCentre : trip.centre
                let z = closeUp ? max(1.5, min(9.0, 0.62 / sin((trip.groundSpread + 0.8) * .pi / 180))) : max(1.5, min(3.4, 46 / (trip.spread + 9)))
                if !touching {
                    // A touch above centre: the fade eats the lower part. Close up the trip stands in the middle of what
                    // shows between the top row and the cards (the lift shrinks as the zoom grows).
                    let plainLat = mid.lat + (closeUp ? 3 / z : -3)
                    // The route and its card in the middle together (not close up: there the photos stand around it).
                    let there = !closeUp && cardTripId == trip.id ? goal : nil
                    let wantLat = there?.lat ?? plainLat
                    var shortest = ((there?.lon ?? mid.lon) - lon).truncatingRemainder(dividingBy: 360)
                    if shortest > 180 { shortest -= 360 }
                    if shortest < -180 { shortest += 360 }
                    lon = ease(lon, lonV, lon + shortest, 2.4); lonV = easeV
                    lat = ease(lat, latV, wantLat, 5.2); latV = easeV
                    aimId = trip.id
                    aimLon = mid.lon
                    aimLat = plainLat
                    aimZoom = CGFloat(z)
                    let tiltOff = abs(lat - wantLat), zoomOff = abs(Double(zoom) - z)
                    arrived = abs(shortest) < 4 && tiltOff < 4 && zoomOff < z * 0.1
                }
                targetZoom = CGFloat(z)
                zoom = CGFloat(ease(Double(zoom), zoomV, z, 5.2)); zoomV = easeV
            }
        }
        // Pinching sets the target directly; catch up quickly, the finger leads.
        if !idle || trips.isEmpty { zoom = CGFloat(ease(Double(zoom), zoomV, Double(targetZoom), 26)); zoomV = easeV }

        let activeId = selectedId ?? (idle && tourPhase == 1 && !trips.isEmpty ? trips[min(tourIdx, trips.count - 1)].id : nil)
        active = activeId.flatMap { id in trips.first { $0.id == id } }

        // The rest step back, eased, and come back the same way.
        if let activeId { recedeId = activeId }
        focus += ((activeId != nil ? 1 : 0) - focus) * (1 - pow(0.004, dt))
        if focus < 0.002 { recedeId = nil }

        stepGlow(activeId)
        if let l = landing {
            l.f = min(1, l.f + l.rate * dt)
            if l.f >= 1 { landing = nil }
        }
        stepStops(trips, activeId)
        stepCard(activeId)
    }

    func trail(_ act: TourTrip) -> Double { min(6, act.total * 0.22) }

    private func stepGlow(_ activeId: String?) {
        // Every highlight starts its trip over.
        if activeId != glowTripId {
            // Whatever was in the air keeps flying, on its own, to the airport it was heading for.
            if let flying = inFlight { landing = flying }
            inFlight = nil
            glowDist = 0; tailDist = 0; glowRuns = 0; holdUntil = 0; glowTripId = activeId; planeAngle = nil
            holdPoint = nil
            // Every dot gets to answer again: a journey starting over has reached none of them yet.
            flares.removeAll()
        }
        let wasFlying = inFlight
        inFlight = nil
        guard let act = active else { return }
        if !act.legs.isEmpty && act.total > ribbonMinDeg {
            let total = act.total
            // A pace with a floor and a ceiling, in degrees per 60 Hz frame.
            let speed = min(0.14, max(0.07, total / (7 * 60)))
            glowRunsNeeded = act.runsNeeded
            if glowRuns < glowRunsNeeded && now >= holdUntil {
                // Away from a stop and up to speed, then off it again at the next.
                let legF = act.head(glowDist)?.f ?? 0.5
                let pace = glowDist >= total ? 1.5 : 0.28 + 0.72 * pow(max(0, sin(.pi * legF)), 0.55)
                let before = glowDist
                glowDist += speed * pace * (dt * 60)
                for arrival in act.arrivals where before < arrival.at && glowDist >= arrival.at {
                    glowDist = arrival.at
                    holdUntil = now + arrival.seconds
                    holdPoint = act.head(arrival.at)?.at
                    break
                }
                // The last stop is an arrival too.
                if before < total && glowDist > total {
                    glowDist = total
                    holdUntil = now + ((act.legs.last?.isFlight ?? false) ? airArrival : endHold)
                    holdPoint = act.head(total)?.at
                }
                if glowDist > total + trail(act) + pauseDeg {
                    if glowRuns + 1 < glowRunsNeeded {
                        glowDist = 0; tailDist = 0
                        flares.removeAll()
                    }
                    glowRuns += 1
                }
            }
            if now >= holdUntil { holdPoint = nil }
            // The flight under way, ready to be handed over if the globe looks at something else next.
            if glowDist <= total, let h = act.head(glowDist), h.flying, case .flight(let a, let b, let len, _) = act.legs[h.leg], len > 0 {
                let flight = wasFlying.flatMap { $0.leg == h.leg ? $0 : nil } ?? Flight(a: a, b: b, len: len, leg: h.leg)
                flight.f = h.f
                flight.rate = speed * 60 / len
                inFlight = flight
            }
            let waiting = now < holdUntil || glowRuns >= glowRunsNeeded
            if waiting {
                // At a stop (or done): the tail runs on into the head, quickly enough to be in before it leaves.
                tailDist = min(glowDist, tailDist + max(speed * 1.5, trail(act) / 40) * (dt * 60))
            } else {
                // On the move: never more than a trail behind, and never ahead of the head.
                tailDist = min(glowDist, max(tailDist, glowDist - trail(act)))
            }
        } else {
            // A city trip has no route to run: its rings play for a while instead.
            glowRunsNeeded = 2
            if now - phaseStart > 5.4 { glowRuns = glowRunsNeeded }
        }
    }

    /// The rings of the dot at lon, lat this frame, as on the web: how far into its ring it is (0 to 1), or -1 for
    /// none. It rings once when the light reaches it (after a landing a beat later), and keeps ringing while the light
    /// stands still there; once the light moves on the ring under way finishes and that is the last.
    func flare(_ lon: Double, _ lat: Double) -> Double {
        let key = flareKey(lon, lat)
        let f: Flare
        if let known = flares[key] { f = known } else { f = Flare(lon: lon, lat: lat); flares[key] = f }
        if f.frame == now { return f.shown }
        f.frame = now
        f.shown = stepFlare(f, lon, lat)
        return f.shown
    }

    private func stepFlare(_ f: Flare, _ lon: Double, _ lat: Double) -> Double {
        if f.ring.isNaN {
            // Reached along the journey, by a light you can see.
            guard headSeen, let act = active, let mark = act.distOf(lon, lat), glowDist >= mark else { return -1 }
            // Landed, but not greeted yet: the ring waits a beat.
            if act.airMarks.contains(where: { abs($0 - mark) < 0.35 }) {
                if f.wait.isNaN {
                    f.wait = now + flareDelay
                    return -1
                }
                if now < f.wait { return -1 }
            }
            f.ring = 0
        }
        let holding = holdsAt(f)
        if f.ring < 0 {
            // Done, but the light has since come to a stop here (an arc passes near a city before it lands there).
            if holding && now < holdUntil { f.ring = 0 } else { return -1 }
        }
        f.ring += dt / ringSeconds
        if f.ring >= 1 { f.ring = holding ? f.ring - 1 : -1 }
        return f.ring
    }

    /// Whether the light stands still at dot f: within 0.6 degrees of where it waits, and the nearest dot there.
    /// Leaving Catania, Taormina and Noto both lay within reach and rang together, while the plane is at one place.
    private func holdsAt(_ f: Flare) -> Bool {
        guard let hold = holdPoint else { return false }
        let d = Geo.angle(hold, LonLat(f.lon, f.lat))
        if d >= 0.6 { return false }
        return !flares.values.contains { $0 !== f && Geo.angle(hold, LonLat($0.lon, $0.lat)) < d - 0.05 }
    }

    private func stepStops(_ trips: [TourTrip], _ activeId: String?) {
        for t in trips where !t.trip.stopDots.isEmpty {
            let want: Double = t.id == activeId ? 1 : 0
            let cur = stopReveal[t.id] ?? 0
            if cur == want { continue }
            // Quicker to appear than to leave.
            let k = 1 - pow(want > cur ? 0.03 : 0.12, dt)
            var next = cur + (want - cur) * k
            if want == 0 && next < 0.005 { next = 0 }
            stopReveal[t.id] = next
        }
    }

    private func stepCard(_ activeId: String?) {
        func perFrame(_ k: Double) -> Double { 1 - pow(1 - k, dt * 60) }
        if activeId != cardTripId {
            // Fold the old card away first; the new one opens once it is gone.
            cardOpacity += (0 - cardOpacity) * perFrame(0.13)
            if cardOpacity < 0.03 {
                cardTripId = activeId; cardOpacity = 0; cardSide = 0; cardWidth = 0; cardSideLocked = false
                cardPref = 0; cardHeight = 0; cardNatural = 0; goal = nil; goalKey = ""
            }
        } else if cardTripId != nil {
            // Only once the camera is (nearly) there: a card opening mid-turn stood over the top row (Mark).
            let target: Double = cardVisible && (aimId != cardTripId || arrived) ? 1 : 0
            // Eases in slower than it fades out: appearing was a pop.
            cardOpacity += (target - cardOpacity) * perFrame(target > cardOpacity ? 0.055 : 0.13)
        }
    }
}

// MARK: Drawing

/// Draws the globe for a camera: land, routes, flights and dots, the trip on show travelled.
struct GlobeCanvas {
    let scene: GlobeScene
    var style: GlobeStyle

    /// The projection for a canvas size and camera, shared by drawing, the card and tap tests.
    static func projection(_ size: CGSize, lon: Double, lat: Double, zoom: CGFloat) -> Ortho {
        let inset: CGFloat = 10
        let radius = (min(size.width, size.height) / 2 - 2 - inset) * zoom
        return Ortho(lon0: lon, lat0: lat, cx: size.width / 2, cy: size.height / 2 + inset, r: radius)
    }

    private func circle(_ c: CGPoint, _ r: CGFloat) -> CGRect { CGRect(x: c.x - r, y: c.y - r, width: r * 2, height: r * 2) }

    /// A colour stepping back: less saturated and toward a middle lightness, as Android's recede().
    private func recede(_ c: Color, _ f: Double) -> Color {
        guard f > 0.001 else { return c }
        var h: CGFloat = 0, s: CGFloat = 0, b: CGFloat = 0, a: CGFloat = 0
        UIColor(c).getHue(&h, saturation: &s, brightness: &b, alpha: &a)
        let target: CGFloat = style.dark ? 0.55 : 0.72
        return Color(hue: Double(h), saturation: Double(s * (1 - 0.72 * CGFloat(f))), brightness: Double(b + (target - b) * 0.6 * CGFloat(f)))
    }

    func draw(_ ctx: inout GraphicsContext, _ size: CGSize, motion: GlobeMotion) {
        let proj = Self.projection(size, lon: motion.lon, lat: motion.lat, zoom: motion.zoom)
        ctx.fill(Path(ellipseIn: CGRect(x: proj.cx - proj.r, y: proj.cy - proj.r, width: proj.r * 2, height: proj.r * 2)), with: .color(style.sphere))
        drawLand(&ctx, proj)
        drawScene(&ctx, proj, motion)
        drawJourney(&ctx, proj, motion)
        drawLanding(&ctx, proj, motion)
        // Your own position while tracking, when Voorkeuren › Eigen locatie says so.
        if let me = Tracker.selfDot {
            let (pt, near) = proj.project(me.lon, me.lat)
            if near {
                ctx.fill(Path(ellipseIn: circle(pt, 9)), with: .color(Color(hex: 0x3B82F6).opacity(0.22)))
                ctx.fill(Path(ellipseIn: circle(pt, 5)), with: .color(.white))
                ctx.fill(Path(ellipseIn: circle(pt, 3.6)), with: .color(Color(hex: 0x3B82F6)))
            }
        }
    }

    private func drawLand(_ ctx: inout GraphicsContext, _ proj: Ortho) {
        var path = Path()
        for ring in Land.rings {
            let n = ring.count / 2
            guard n > 2 else { continue }
            var points: [CGPoint] = []
            points.reserveCapacity(n)
            var near = [Bool](repeating: false, count: n)
            var nearCount = 0
            for i in 0..<n {
                let (pt, v) = proj.project(ring[i * 2], ring[i * 2 + 1])
                near[i] = v
                if v { nearCount += 1 }
                points.append(pt)
            }
            guard nearCount > 0 else { continue }
            if nearCount == n {
                path.addLines(points)
                path.closeSubpath()
                continue
            }
            // As on Android: the near points, and where the land goes round the back, the horizon from where it leaves
            // to where it comes back, the short way. Pushing each hidden point onto the rim went wrong for land around
            // the point straight behind the globe (the Americas seen from East Asia): its rim ran all the way round,
            // and Siberia and the Pacific under it showed in each other's colours (Mark).
            var out: [CGPoint] = []
            out.reserveCapacity(n + 64)
            var s = 0
            while !(near[s] && !near[(s + n - 1) % n]) { s += 1 }
            for k in 0..<n {
                let i = (s + k) % n
                guard near[i] else { continue }
                out.append(points[i])
                let leave = (i + 1) % n
                if near[leave] { continue }
                var back = leave
                while !near[back] { back = (back + 1) % n }
                let from = proj.horizonAngle(ring, i, leave)
                let to = proj.horizonAngle(ring, (back + n - 1) % n, back)
                let turn = ((to - from).truncatingRemainder(dividingBy: 2 * .pi) + 3 * .pi).truncatingRemainder(dividingBy: 2 * .pi) - .pi
                let steps = max(1, Int((abs(turn) / (4 * .pi / 180)).rounded(.up)))
                for q in 0...steps {
                    let a = from + turn * Double(q) / Double(steps)
                    out.append(CGPoint(x: proj.cx + CGFloat(cos(a)) * proj.r, y: proj.cy - CGFloat(sin(a)) * proj.r))
                }
            }
            path.addLines(out)
            path.closeSubpath()
        }
        ctx.fill(path, with: .color(style.land), style: FillStyle(eoFill: true))
    }

    private func drawScene(_ ctx: inout GraphicsContext, _ proj: Ortho, _ motion: GlobeMotion) {
        let dark = style.dark
        let recedeId = motion.recedeId
        func colorOf(_ trip: Trip) -> Color {
            let c = scene.color(trip, dark: dark)
            return recedeId == nil ? c : recede(c, 1 - motion.standing(trip.id))
        }

        // Routes; the trip on show goes last, so it lies on top.
        for pass in 0...1 {
            for run in scene.runs where (pass == 1) == (run.trip.id == recedeId) {
                var path = Path()
                var open = false
                for p in run.pts {
                    let (pt, near) = proj.project(p.lon, p.lat)
                    if !near { open = false; continue }
                    if open { path.addLine(to: pt) } else { path.move(to: pt) }
                    open = true
                }
                let fade = 0.34 + 0.66 * motion.standing(run.trip.id)
                let color = colorOf(run.trip)
                if run.dashed {
                    ctx.stroke(path, with: .color(color.opacity(0.6 * fade)), style: StrokeStyle(lineWidth: 1.8, lineCap: .round, lineJoin: .round, dash: [2, 7]))
                } else {
                    ctx.stroke(path, with: .color(color.opacity(0.95 * fade)), style: StrokeStyle(lineWidth: style.routeWidth, lineCap: .round, lineJoin: .round))
                }
            }
        }

        // Flights: grey dashed bows; a shared one is as present as its most present trip.
        for pass in 0...1 {
            for bow in scene.bows {
                let mine = recedeId.map { bow.tripIds.contains($0) } ?? false
                guard (pass == 1) == mine else { continue }
                let k = 0.3 + 0.7 * (bow.tripIds.map { motion.standing($0) }.max() ?? 1)
                let rgb = dark ? Color(red: 165 / 255, green: 175 / 255, blue: 187 / 255) : Color(red: 105 / 255, green: 115 / 255, blue: 128 / 255)
                let alpha = (dark ? 0.9 : 0.85) * k
                // Going over the horizon a bow fades away slowly, and behind the globe there is nothing (Mark): it used
                // to go on faintly there, which read as a line right through the earth.
                let seen = bow.pts.indices.map { proj.projectSeen(bow.pts[$0].lon, bow.pts[$0].lat, lift: bow.lifts[$0]) }
                guard seen.contains(where: { $0.1 > 0 }) else { continue }
                if seen.allSatisfy({ $0.1 >= 1 }) {
                    var path = Path()
                    path.addLines(seen.map(\.0))
                    ctx.stroke(path, with: .color(rgb.opacity(alpha)), style: StrokeStyle(lineWidth: 1.2, lineCap: .round, dash: [2, 5]))
                } else {
                    for (level, path) in fadingDashes(seen).enumerated() where !path.isEmpty {
                        ctx.stroke(path, with: .color(rgb.opacity(alpha * Double(level) / Double(bowLevels))), style: StrokeStyle(lineWidth: 1.2, lineCap: .round))
                    }
                }
            }
        }

        let airportColor = dark ? Color(red: 150 / 255, green: 160 / 255, blue: 172 / 255).opacity(0.9) : Color(red: 120 / 255, green: 128 / 255, blue: 140 / 255).opacity(0.85)
        for ap in scene.airports {
            let (pt, near) = proj.project(ap.lon, ap.lat)
            if near { ctx.fill(Path(ellipseIn: circle(pt, 2.6)), with: .color(airportColor)) }
        }

        let ds = CGFloat(min(1.12, 0.75 * pow(Double(motion.zoom), 0.21)))
        let rimColor = dark ? Color(red: 20 / 255, green: 25 / 255, blue: 32 / 255).opacity(0.65) : Color.white.opacity(0.9)
        // Voorkeuren › Globe › Altijd: every other trip's stops too, small and quiet.
        if Prefs.globeStopsAlways {
            for trip in scene.trips where (motion.stopReveal[trip.id] ?? 0) < 0.012 {
                let color = colorOf(trip)
                for s in scene.freeStops[trip.id] ?? [] {
                    let (pt, near) = proj.project(s.lon, s.lat)
                    guard near else { continue }
                    let r = 2.3 * ds
                    ctx.fill(Path(ellipseIn: circle(pt, r)), with: .color(color.opacity(0.85)))
                    ctx.stroke(Path(ellipseIn: circle(pt, r)), with: .color(rimColor.opacity(0.85)), lineWidth: 0.9)
                }
            }
        }
        // The stops of the trip on show, one after another in travel order, each popping in.
        for trip in scene.trips {
            guard let reveal = motion.stopReveal[trip.id], reveal >= 0.012, let stops = scene.freeStops[trip.id], !stops.isEmpty else { continue }
            let color = colorOf(trip)
            let head = reveal * (Double(stops.count - 1) * 0.06 + 0.45)
            for (i, s) in stops.enumerated() {
                // Read before anything can skip the dot, so one that turned out of sight while ringing does not ring on.
                let ring = motion.flare(s.lon, s.lat)
                let local = min(1, max(0, (head - Double(i) * 0.06) / 0.45))
                let (pt, near) = proj.project(s.lon, s.lat)
                guard local > 0, near else { continue }
                // Ease-out-back: it overshoots a touch and settles.
                let k = local - 1
                let pop = 1 + 2.3 * k * k * k + 1.5 * k * k
                // Reached by the light: it swells and a ring leaves its edge, fading on its way out (as on the web).
                let r = 3.1 * ds * CGFloat(pop) * CGFloat(1 + 0.5 * swell(ring))
                let a = min(1, local * 1.6)
                if ring >= 0 {
                    ctx.stroke(Path(ellipseIn: circle(pt, r + CGFloat(1.2 + 8 * ring))), with: .color(color.opacity(a * 0.6 * pow(1 - ring, 1.4))), lineWidth: CGFloat(1.8 * (1 - ring)))
                }
                ctx.fill(Path(ellipseIn: circle(pt, r)), with: .color(color.opacity(a)))
                ctx.stroke(Path(ellipseIn: circle(pt, r)), with: .color(rimColor.opacity(a)), lineWidth: 1.1)
            }
        }

        for place in scene.places {
            let (pt, near) = proj.project(place.at.lon, place.at.lat)
            guard near else { continue }
            // Reached by the light: the dot swells and throws a ring; after a landing two, a beat after touchdown.
            let ring = motion.flare(place.at.lon, place.at.lat)
            let dot = 4.5 * ds * CGFloat(1 + 0.4 * swell(ring))
            // While a trip is on show, every dot it touches holds its colour.
            let trip = place.members.first { $0.id == motion.active?.id } ?? place.members[0]
            if ring >= 0 {
                ctx.stroke(Path(ellipseIn: circle(pt, dot + CGFloat(1.5 + 10 * ring))), with: .color(colorOf(trip).opacity(0.6 * pow(1 - ring, 1.4))), lineWidth: CGFloat(2 * (1 - ring)))
            }
            ctx.fill(Path(ellipseIn: circle(pt, dot)), with: .color(colorOf(trip)))
            if trip.notStarted {
                ctx.stroke(Path(ellipseIn: circle(pt, dot)), with: .color(dark ? Color(red: 235 / 255, green: 240 / 255, blue: 247 / 255) : .white), lineWidth: 2)
            } else {
                ctx.stroke(Path(ellipseIn: circle(pt, dot)), with: .color(rimColor), lineWidth: 1.2)
            }
        }
    }

    /// The trip on show, travelled: a head of light with a fading ribbon along the ground, a grey contrail and a
    /// small plane along a flight, or breathing rings for a city trip with no route to run.
    private func drawJourney(_ ctx: inout GraphicsContext, _ proj: Ortho, _ motion: GlobeMotion) {
        motion.headSeen = false
        guard let act = motion.active else { return }
        let glow = scene.color(act.trip, dark: style.dark)
        let total = act.total
        if act.legs.isEmpty || total <= ribbonMinDeg {
            drawCityRings(&ctx, proj, motion, act, glow)
            return
        }
        let trail = motion.trail(act)
        // From the head back to where the tail is: shorter while the head waits at a stop and the tail runs into it.
        let span = max(0, motion.glowDist - motion.tailDist)
        // Fading as it shortens, so arriving reads as the light running on and going out, not a streak left behind.
        let left = min(1, span / max(trail, 1e-6))
        // Where the head is, for the dots to ring as it reaches them: only a head on the near side counts.
        if motion.glowDist <= total, let h = act.head(motion.glowDist), proj.project(h.at.lon, h.at.lat).1 { motion.headSeen = true }
        // Sampled head to tail; a sample off the route is dropped, so the ribbon slides on and off.
        var samples: [(CGPoint, Double, Bool)] = []
        for i in 0...28 {
            let t = Double(i) / 28
            let d = motion.glowDist - span * t
            guard d >= 0, d <= total, let h = act.head(d) else { continue }
            let lift = h.flying ? bowLift(act.legs[h.leg].len, h.f) : 0
            let (pt, near) = proj.project(h.at.lon, h.at.lat, lift: lift)
            guard near else { continue }
            samples.append((pt, t, h.flying))
        }
        // Behind a plane the trail is a contrail: grey and thin.
        let contrail = style.dark ? Color(red: 186 / 255, green: 195 / 255, blue: 205 / 255) : Color(red: 128 / 255, green: 137 / 255, blue: 148 / 255)
        for pass in 0...1 {
            let width: CGFloat = pass == 0 ? 9 : 2.8
            let peak = pass == 0 ? 0.22 : 0.95
            for i in samples.indices.dropFirst() {
                let (a, _, _) = samples[i - 1]
                let (b, t, air) = samples[i]
                // A segment that leapt across the globe.
                if hypot(b.x - a.x, b.y - a.y) > 60 { continue }
                let fade = (1 - t) * (1 - t)
                var line = Path()
                line.move(to: a)
                line.addLine(to: b)
                ctx.stroke(line, with: .color((air ? contrail : glow).opacity(peak * fade * left * (air ? 0.45 : 1))), style: StrokeStyle(lineWidth: width, lineCap: .round))
            }
        }

        // In the air the head is a plane, flying the bow it drew.
        guard motion.glowDist <= total, let h = act.head(motion.glowDist), h.flying, case .flight(let la, let lb, let len, _) = act.legs[h.leg] else {
            motion.planeAngle = nil
            return
        }
        let f = h.f
        let (hp, near) = proj.project(h.at.lon, h.at.lat, lift: bowLift(len, f))
        guard near else { return }
        // Heading from a step either way along the same curve.
        let fa = min(1, f + 0.01), fb = max(0, f - 0.01)
        let pa = slerp(la, lb, fa), pb = slerp(la, lb, fb)
        let (A, okA) = proj.project(pa.lon, pa.lat, lift: bowLift(len, fa))
        let (B, okB) = proj.project(pb.lon, pb.lat, lift: bowLift(len, fb))
        let target = okA && okB ? atan2(Double(A.y - B.y), Double(A.x - B.x)) : 0
        if let prev = motion.planeAngle {
            // The shortest way round, eased so it never twitches under the moving camera.
            var delta = (target - prev + .pi * 3).truncatingRemainder(dividingBy: .pi * 2) - .pi
            if delta < -.pi { delta += .pi * 2 }
            motion.planeAngle = prev + delta * (1 - pow(0.0001, motion.dt))
        } else {
            motion.planeAngle = target
        }
        drawPlane(&ctx, hp, angle: motion.planeAngle ?? 0, ends: min(f, 1 - f))
    }

    /// The small grey plane at `at`, nose along `angle`: small at both gates, full size in the cruise, fading over the
    /// same stretch (`ends` is how far it is from the nearer gate).
    private func drawPlane(_ ctx: inout GraphicsContext, _ at: CGPoint, angle: Double, ends: Double) {
        let scale = 8 * (0.5 + 0.5 * min(1, ends / 0.2))
        let alpha = min(1, ends / 0.07)
        guard alpha > 0.01 else { return }
        let planeColor = style.dark ? Color(hex: 0xCDD5DE) : Color(hex: 0x79838F)
        let rotate = CGAffineTransform(rotationAngle: angle).scaledBy(x: scale, y: scale)
        let shape = GlobeCanvas.plane.applying(rotate)
        ctx.fill(shape.applying(CGAffineTransform(translationX: at.x, y: at.y + 1.2)), with: .color(Color(red: 10 / 255, green: 14 / 255, blue: 20 / 255).opacity(0.22 * alpha)))
        ctx.fill(shape.applying(CGAffineTransform(translationX: at.x, y: at.y)), with: .color(planeColor.opacity(alpha)))
    }

    /// A plane finishing a flight nobody is watching any more: it lands where it was going with a stub of contrail
    /// behind it, so tapping another trip does not make it vanish over the sea (as on the web).
    private func drawLanding(_ ctx: inout GraphicsContext, _ proj: Ortho, _ motion: GlobeMotion) {
        guard let l = motion.landing else { return }
        let f = l.f
        func spot(_ t: Double) -> (CGPoint, Bool) {
            let p = slerp(l.a, l.b, t)
            return proj.project(p.lon, p.lat, lift: bowLift(l.len, t))
        }
        let (hp, near) = spot(f)
        guard near else { return }
        let contrail = style.dark ? Color(red: 186 / 255, green: 195 / 255, blue: 205 / 255) : Color(red: 128 / 255, green: 137 / 255, blue: 148 / 255)
        for i in 1...6 {
            let back = f - 0.06 * Double(i) / 6
            let next = f - 0.06 * Double(i - 1) / 6
            if back < 0 { break }
            let (a, okA) = spot(back)
            let (b, okB) = spot(next)
            guard okA, okB else { continue }
            var line = Path()
            line.move(to: a)
            line.addLine(to: b)
            ctx.stroke(line, with: .color(contrail.opacity(0.4 * (1 - Double(i) / 6))), style: StrokeStyle(lineWidth: 2.4, lineCap: .round))
        }
        let (A, okA) = spot(min(1, f + 0.01))
        let (B, okB) = spot(max(0, f - 0.01))
        drawPlane(&ctx, hp, angle: okA && okB ? atan2(Double(A.y - B.y), Double(A.x - B.x)) : 0, ends: min(f, 1 - f))
    }

    /// How much a ringing dot is swollen: once up and back per ring.
    private func swell(_ ring: Double) -> Double { ring >= 0 ? sin(.pi * ring) : 0 }

    /// A city trip: a breathing halo and two rings a beat apart.
    private func drawCityRings(_ ctx: inout GraphicsContext, _ proj: Ortho, _ motion: GlobeMotion, _ act: TourTrip, _ glow: Color) {
        let spot = act.segments.first?.first ?? act.anchor
        let (at, near) = proj.project(spot.lon, spot.lat)
        guard near else { return }
        let period = 2.8
        let breathe = 0.5 + 0.5 * sin(motion.seconds / period * .pi * 2)
        let haloR = CGFloat(14 + breathe * 5)
        ctx.fill(Path(ellipseIn: circle(at, haloR)), with: .radialGradient(
            Gradient(stops: [.init(color: glow.opacity(0.26 + breathe * 0.12), location: 0), .init(color: glow.opacity(0.1), location: 0.55), .init(color: glow.opacity(0), location: 1)]),
            center: at, startRadius: 0, endRadius: haloR))
        for offset in [0.0, 0.5] {
            let x = motion.seconds / period + offset
            let phase = x - floor(x)
            // Ease-out quart: quick out of the dot, then drifting.
            let e = 1 - pow(1 - phase, 4)
            let r = CGFloat(5.5 + e * 21)
            let a = 0.6 * min(1, phase * 3) * (1 - e)
            ctx.stroke(Path(ellipseIn: circle(at, r)), with: .color(glow.opacity(a)), lineWidth: CGFloat(max(0.6, 2.4 * (1 - e))))
        }
    }

    /// The web's airliner outline, half length 1, nose at +x.
    static let plane: Path = {
        let half: [CGFloat] = [1, 0, 0.55, 0.13, 0.12, 0.14, -0.06, 0.86, -0.3, 0.86, -0.28, 0.14, -0.72, 0.13, -0.8, 0.46, -0.97, 0.46, -1, 0.05]
        var p = Path()
        p.move(to: CGPoint(x: 1, y: 0))
        for i in stride(from: 0, to: half.count, by: 2) { p.addLine(to: CGPoint(x: half[i], y: half[i + 1])) }
        for i in stride(from: half.count - 2, through: 0, by: -2) { p.addLine(to: CGPoint(x: half[i], y: -half[i + 1])) }
        p.closeSubpath()
        return p
    }()
}

// MARK: Hero

/// The globe as a hero, on the homepage and the login page alike: it turns in on arrival, turns and tilts under a
/// drag (with a little inertia), pinches from 1 to 12 times closer, and tours the trips when left alone. A tap on
/// a trip frames it and travels its journey; its name card unfolds from its dot and opens the trip.
struct GlobeHero<Overlay: View>: View {
    let trips: [Trip]
    var tour = true
    var onOpen: ((String) -> Void)? = nil
    var closeUp = false
    @ViewBuilder var overlay: (CGFloat) -> Overlay
    @Environment(\.colorScheme) private var scheme
    @Environment(\.scenePhase) private var phase
    @State private var motion: GlobeMotion
    @State private var scene: GlobeScene?
    @State private var visible = true
    @State private var pinchStart: CGFloat?
    @State private var size: CGSize = .zero
    /// The bottom of the row over the globe (the logo and your face), which the card stays under.
    @State private var rowBottom: CGFloat = 0

    init(trips: [Trip], tour: Bool = true, onOpen: ((String) -> Void)? = nil, closeUp: Bool = false, centerLon: Double = 8,
         @ViewBuilder overlay: @escaping (CGFloat) -> Overlay) {
        self.trips = trips
        self.tour = tour
        self.onOpen = onOpen
        self.closeUp = closeUp
        self.overlay = overlay
        let m = GlobeMotion(intro: !Launch.shot, centerLon: centerLon)
        m.closeUp = closeUp
        _motion = State(initialValue: m)
    }

    var body: some View {
        let scene = currentScene
        let renderer = GlobeCanvas(scene: scene, style: .home(dark: scheme == .dark))
        TimelineView(.animation(paused: !visible || phase != .active)) { tl in
            let _ = motion.step(tl.date, trips: scene.tour, tour: tour)
            // This frame's camera captured by value, so the canvas redraws every frame with it.
            let frame = (tl.date, motion.lon, motion.lat, motion.zoom)
            ZStack(alignment: .top) {
                Canvas { ctx, size in
                    let _ = frame
                    renderer.draw(&ctx, size, motion: motion)
                }
                .clipped()
                overlay(motion.zoom)
                    .onGeometryChange(for: CGFloat.self) { $0.size.height } action: { rowBottom = $0 }
                card(scene)
            }
        }
        .onGeometryChange(for: CGSize.self) { $0.size } action: { size = $0 }
        .onChange(of: closeUp, initial: true) { _, on in motion.closeUp = on }
        .onChange(of: GlobeScene.key(trips), initial: true) { _, key in
            if self.scene?.key != key { self.scene = GlobeScene(trips: trips) }
        }
        .contentShape(Rectangle())
        .gesture(SidewaysPan(
            onBegin: { motion.touching = true; motion.stopFling(); motion.touched() },
            onChange: { dx, dy in motion.drag(dx, dy) },
            onEnd: { vx in
                motion.fling(vx, 0)
                motion.touching = false
                motion.touched()
            }
        ))
        .simultaneousGesture(
            MagnifyGesture()
                .onChanged { v in
                    motion.touching = true
                    let start = pinchStart ?? motion.zoom
                    pinchStart = start
                    motion.pinch(to: start * v.magnification)
                }
                .onEnded { _ in pinchStart = nil; motion.touching = false; motion.touched() }
        )
        .simultaneousGesture(SpatialTapGesture().onEnded { v in tap(v.location, scene) })
        .onScrollVisibilityChange(threshold: 0.05) { visible = $0 }
        .onAppear {
            visible = true
            if !Launch.shot { motion.touched() }
        }
        .onDisappear { visible = false }
        .accessibilityLabel("Wereldbol met je reizen")
    }

    private var currentScene: GlobeScene {
        if let scene, scene.key == GlobeScene.key(trips) { return scene }
        return GlobeScene(trips: trips)
    }

    /// A tap near a trip's route or dots frames it; a second tap, or one beside every trip, lets go.
    private func tap(_ point: CGPoint, _ scene: GlobeScene) {
        let proj = GlobeCanvas.projection(size, lon: motion.lon, lat: motion.lat, zoom: motion.zoom)
        var best: (String, Double)?
        for trip in scene.tour {
            for p in trip.hitPoints {
                let (pt, near) = proj.project(p.lon, p.lat)
                guard near else { continue }
                let d = hypot(Double(pt.x - point.x), Double(pt.y - point.y))
                if d < 22 && d < (best?.1 ?? .infinity) { best = (trip.id, d) }
            }
        }
        if best != nil { Haptic.select() }
        motion.tap(best?.0)
    }

    /// Turns the camera's goal until the trip's route stands in the middle, or as near to it as its card beside it lets it:
    /// the card may go out to the logo's own edge (Mark). Under the row with the logo, by how both lie on screen for the camera that is going there, a few steps at most, then kept.
    private func aim(_ scene: GlobeScene, _ id: String, dot at: LonLat, card: CGSize, side: CGFloat, gap: CGFloat) {
        let key = "\(id)/\(side)/\(Int(card.width))x\(Int(card.height))/\(Int(size.width))x\(Int(size.height))/\(Int(rowBottom))/\(motion.aimZoom)"
        guard motion.goalKey != key else { return }
        motion.goalKey = key
        let points = scene.runs.filter { $0.trip.id == id }.flatMap(\.pts)
        var goal = motion.goal ?? (motion.aimLon, motion.aimLat)
        for _ in 0..<6 {
            let proj = GlobeCanvas.projection(size, lon: goal.lon, lat: goal.lat, zoom: motion.aimZoom)
            let (dot, near) = proj.project(at.lon, at.lat)
            guard near else { return }
            var route = CGRect(origin: dot, size: .zero)
            for p in points {
                let (pt, near) = proj.project(p.lon, p.lat)
                if near { route = route.union(CGRect(origin: pt, size: .zero)) }
            }
            let box = route.union(CGRect(x: side > 0 ? dot.x : dot.x - gap - card.width, y: dot.y - card.height / 2, width: gap + card.width, height: card.height))
            // How far it can go either way with both on screen; with no room for both, the two share the middle.
            let edge: CGFloat = 18
            let left = edge - box.minX, right = size.width - edge - box.maxX
            let dx = left <= right ? min(max(size.width / 2 - route.midX, left), right) : size.width / 2 - box.midX
            // The middle of the globe as it shows: its foot fades away under the list, its top lies under the clock.
            let top = max(rowBottom + 8, size.height / 2 + 4 - box.height / 2)
            let move = CGVector(dx: dx, dy: top - box.minY)
            if abs(move.dx) < 0.5 && abs(move.dy) < 0.5 { break }
            goal = proj.camera(putting: at, at: CGPoint(x: dot.x + move.dx, y: dot.y + move.dy))
        }
        motion.goal = goal
    }

    /// The trip's flight bows and route as they are on screen now, cut where they go round the back.
    private static func cardLines(_ scene: GlobeScene, _ id: String, _ proj: Ortho) -> [[CGPoint]] {
        var out: [[CGPoint]] = []
        func add(_ pts: [LonLat], _ lifts: [Double]?) {
            var cur: [CGPoint] = []
            for (i, p) in pts.enumerated() {
                let (pt, near) = proj.project(p.lon, p.lat, lift: lifts?[i] ?? 0)
                if near { cur.append(pt) } else { if cur.count >= 2 { out.append(cur) }; cur = [] }
            }
            if cur.count >= 2 { out.append(cur) }
        }
        for b in scene.bows where b.tripIds.contains(id) { add(b.pts, b.lifts) }
        for r in scene.runs where r.trip.id == id { add(r.pts, nil) }
        return out
    }

    /// The name card of the trip on show: it unfolds from the trip's dot, on the side away from the rest of the
    /// trip, and opens the trip on a tap. Small, with a point towards its dot instead of a dot of its own, and never
    /// over the dot (Mark): it goes to the other side when it does not fit, and a long name is cut short so it
    /// always fits on the roomier side.
    @ViewBuilder private func card(_ scene: GlobeScene) -> some View {
        if let id = motion.cardTripId, let tour = scene.tour.first(where: { $0.id == id }), size.width > 0 {
            let proj = GlobeCanvas.projection(size, lon: motion.lon, lat: motion.lat, zoom: motion.zoom)
            // The dot of this trip nearest to where it begins, as Android and the web.
            let at = scene.places.filter { $0.members.contains { $0.id == id } }.min { Geo.angle($0.at, tour.anchor) < Geo.angle($1.at, tour.anchor) }?.at ?? tour.anchor
            let (pt, near) = proj.project(at.lon, at.lat)
            // Gone once its dot is off the globe or off the screen: it never lets go of the dot.
            let _ = motion.cardVisible = near && pt.x > 0 && pt.x < size.width && pt.y > 0 && pt.y < size.height - 40
            // Clear of the screen's edge and the account button (Mark: it ran into both).
            let gap: CGFloat = 9, margin: CGFloat = 16
            // The camera is bringing this trip in and will make room for the card on either side.
            let coming = motion.aimId == id && !motion.closeUp
            let _ = {
                // Open until the card is plain to see, then kept, so it never swaps sides on screen.
                if !motion.cardSideLocked {
                    // Which side leaves the trip's own flights and route clear: judged where the camera is going, since
                    // the card shows long before it gets there (Mark: Japan's card stood over Japan).
                    var judge = proj, dot = pt, ok = true
                    if motion.aimId == id {
                        judge = GlobeCanvas.projection(size, lon: motion.aimLon, lat: motion.aimLat, zoom: motion.aimZoom)
                        let (ap, an) = judge.project(at.lon, at.lat)
                        dot = ap; ok = an
                    }
                    if ok {
                        // The card's own size once it has been laid out, else about a short name's.
                        let reach: CGFloat = motion.cardWidth > 0 ? motion.cardWidth : 150
                        let halfH: CGFloat = motion.cardHeight > 0 ? motion.cardHeight / 2 + 4 : 24
                        motion.cardPref = CardSide.pick(runs: Self.cardLines(scene, id, judge), dot: dot, gap: gap, reach: reach, halfH: halfH)
                    }
                    // The side the lines leave free; else away from the rest of the trip.
                    var want: CGFloat = CGFloat(motion.cardPref)
                    if want == 0 {
                        // Judged where the camera is going too: on the turning camera a north to south trip (Lapland)
                        // swapped sides every frame, the camera chased the card and never arrived, so it never opened.
                        let (c, _) = judge.project(tour.centre.lon, tour.centre.lat)
                        want = c.x >= dot.x ? -1 : 1
                    }
                    if want != motion.cardSide { motion.cardSide = want }
                    if motion.cardOpacity > CardSide.lock { motion.cardSideLocked = true }
                }
                // The camera can move the dot after the side was chosen: when the card no longer fits there it would
                // slide over its own dot (Mark), so it goes to the other side, where it does fit. Not while the camera
                // holds the trip: it makes that room itself, and flipped in its last few points the card lies over the route.
                if motion.cardWidth > 0 && motion.cardSide != 0 && !coming {
                    let fit = NameCard.side(prefer: motion.cardSide, dotX: pt.x, width: motion.cardWidth, screen: size.width, gap: gap, margin: margin)
                    if fit != motion.cardSide { motion.cardSide = fit }
                }
            }()
            let side = motion.cardSide == 0 ? 1 : motion.cardSide
            // A small card (Mark: they were far too wide): one line, a long name ends in dots. Beside a dot that stands
            // near the edge, what there is room for.
            let name = NameLimit.short(tour.trip.title, max: NameLimit.globe)
            let widest = size.width * 0.7
            let room = coming ? widest : min(widest, max(pt.x, size.width - pt.x) - gap - margin)
            let textMax = max(70, room - NameCard.chrome(arrow: onOpen != nil))
            let _ = {
                guard coming, motion.cardSide != 0, motion.cardNatural > 0, motion.cardHeight > 0 else { return }
                aim(scene, id, dot: at, card: CGSize(width: min(motion.cardNatural, widest), height: motion.cardHeight), side: motion.cardSide, gap: gap)
            }()
            let o = motion.cardOpacity
            Button { if o > 0.6 { onOpen?(id) } } label: {
                HStack(spacing: 5) {
                    VStack(alignment: .leading, spacing: 0) {
                        Text(name).font(.outfit(12.5, 600)).foregroundStyle(Brand.ink).lineLimit(1)
                        Text(tour.trip.dates).font(.inter(10.5, 500)).foregroundStyle(Brand.inkSoft).lineLimit(1)
                    }
                    .frame(maxWidth: textMax, alignment: .leading)
                    if onOpen != nil {
                        Image(systemName: "chevron.right").font(.system(size: 9, weight: .bold)).foregroundStyle(Brand.inkSoft)
                    }
                }
                .padding(.leading, NameCard.inset + (side > 0 ? NameCard.point : 0))
                .padding(.trailing, NameCard.inset - 2 + (side < 0 ? NameCard.point : 0))
                .padding(.vertical, 5)
                .glassEffect(.regular.interactive(), in: NameCardShape(side: side, point: NameCard.point))
                .fixedSize()
                .onGeometryChange(for: CGSize.self) { $0.size } action: { motion.cardWidth = $0.width; motion.cardHeight = $0.height }
                // The width its name wants, however little room it is given now.
                .background(alignment: .leading) {
                    VStack(alignment: .leading, spacing: 0) {
                        Text(name).font(.outfit(12.5, 600)).lineLimit(1)
                        Text(tour.trip.dates).font(.inter(10.5, 500)).lineLimit(1)
                    }
                    .fixedSize()
                    .opacity(0)
                    .onGeometryChange(for: CGFloat.self) { $0.size.width } action: { motion.cardNatural = $0 + NameCard.chrome(arrow: onOpen != nil) }
                }
            }
            .buttonStyle(.plain)
            .allowsHitTesting(onOpen != nil && o > 0.6)
            .opacity(o)
            .scaleEffect(0.86 + 0.14 * o, anchor: side > 0 ? .leading : .trailing)
            // Always at its dot, also while the globe still turns: held back at the edge it stood still beside a moving
            // trip and pointed at nothing (Mark). The camera makes the room.
            .alignmentGuide(.leading) { d in -(side > 0 ? pt.x + gap : pt.x - gap - d.width) }
            .alignmentGuide(.top) { d in -(pt.y - d.height / 2) }
            .frame(width: size.width, height: size.height, alignment: .topLeading)
        }
    }
}

/// The globe's name card: a small rounded card with a point towards its trip's dot.
enum NameCard {
    /// How far the point sticks out, and the card's own inner edge.
    static let point: CGFloat = 6
    static let inset: CGFloat = 9

    /// Everything around the name: both edges, the point, and the arrow with its spacing.
    static func chrome(arrow: Bool) -> CGFloat { inset * 2 - 2 + point + (arrow ? 5 + 8 : 0) }

    /// The side the card goes: the one asked for when it fits there, else the other one when it fits there.
    static func side(prefer: CGFloat, dotX: CGFloat, width: CGFloat, screen: CGFloat, gap: CGFloat, margin: CGFloat) -> CGFloat {
        let fitsRight = dotX + gap + width <= screen - margin
        let fitsLeft = dotX - gap - width >= margin
        if prefer > 0 { return fitsRight || !fitsLeft ? 1 : -1 }
        return fitsLeft || !fitsRight ? -1 : 1
    }
}

/// Which side of its dot the name card goes, so it hides as little as possible of the trip's own lines.
enum CardSide {
    /// Opacity from which a card keeps its side: it is plain to see by then, and moving would be a jump.
    static let lock = 0.08

    /// The card is a `reach` wide, 2 * `halfH` tall box starting `gap` from the dot on one side; the side with less
    /// of `runs` (the trip's lines on screen) under that box wins (-1 left, 1 right). 0 when nothing is near or the
    /// two are about equal: the caller's own rule decides then.
    static func pick(runs: [[CGPoint]], dot: CGPoint, gap: CGFloat, reach: CGFloat, halfH: CGFloat) -> Int {
        let step = max(1, reach / 60)
        var left: CGFloat = 0, right: CGFloat = 0
        for run in runs where run.count >= 2 {
            for i in 1..<run.count {
                let a = run[i - 1], b = run[i]
                let len = hypot(b.x - a.x, b.y - a.y)
                let n = max(1, Int((len / step).rounded(.up)))
                let piece = len / CGFloat(n)
                for k in 0..<n {
                    let t = (CGFloat(k) + 0.5) / CGFloat(n)
                    let x = a.x + (b.x - a.x) * t - dot.x, y = a.y + (b.y - a.y) * t - dot.y
                    if abs(y) > halfH { continue }
                    if x >= gap && x <= gap + reach { right += piece }
                    else if -x >= gap && -x <= gap + reach { left += piece }
                }
            }
        }
        // About equal (or both clear): not worth moving the card for.
        if abs(left - right) <= reach * 0.05 { return 0 }
        return left < right ? -1 : 1
    }
}

/// The name card's outline: a rounded card with a small rounded point in the middle of the side facing the dot.
struct NameCardShape: Shape {
    var side: CGFloat
    /// How far the point sticks out (`NameCard.point`).
    var point: CGFloat = 6
    nonisolated func path(in rect: CGRect) -> Path {
        let p = point
        let body = side > 0 ? rect.inset(by: UIEdgeInsets(top: 0, left: p, bottom: 0, right: 0)) : rect.inset(by: UIEdgeInsets(top: 0, left: 0, bottom: 0, right: p))
        let card = Path(roundedRect: body, cornerRadius: min(12, body.height / 2), style: .continuous)
        let half: CGFloat = 6.5
        let mid = rect.midY
        let edge = side > 0 ? body.minX : body.maxX
        let tip = side > 0 ? rect.minX : rect.maxX
        let lean: CGFloat = side > 0 ? 1.5 : -1.5
        var nub = Path()
        nub.move(to: CGPoint(x: edge + (side > 0 ? 1 : -1), y: mid - half))
        nub.addQuadCurve(to: CGPoint(x: tip, y: mid), control: CGPoint(x: tip + lean, y: mid - 2.2))
        nub.addQuadCurve(to: CGPoint(x: edge + (side > 0 ? 1 : -1), y: mid + half), control: CGPoint(x: tip + lean, y: mid + 2.2))
        nub.closeSubpath()
        // One outline, so the glass has no seam where the point meets the card.
        return card.union(nub)
    }
}

extension GlobeHero where Overlay == EmptyView {
    init(trips: [Trip], tour: Bool = true) {
        self.init(trips: trips, tour: tour, onOpen: nil) { _ in EmptyView() }
    }
}

/// Every airport you fly out of counts as home, as on the web: a flight or a track from one of them gets no
/// trip dot (nor the trip's name) there. Your airports from Instellingen, else Schiphol and Eindhoven.
enum HomeAirports {
    private static let known: [String: LonLat] = [
        "AMS": LonLat(4.7683, 52.3105), "EIN": LonLat(5.3745, 51.4501), "RTM": LonLat(4.4379, 51.9569),
        "GRQ": LonLat(6.5794, 53.1197), "MST": LonLat(5.7701, 50.9117), "BRU": LonLat(4.4844, 50.9014),
        "CRL": LonLat(4.4538, 50.4592), "DUS": LonLat(6.7668, 51.2895), "NRN": LonLat(6.1542, 51.6024),
    ]
    static var points: [LonLat] {
        let codes = Prefs.airports.isEmpty ? ["AMS", "EIN"] : Prefs.airports
        let found = codes.compactMap { known[$0] }
        return found.isEmpty ? [Demo.homeAirport] : found
    }
    static func contains(_ p: LonLat, within: Double = 0.4) -> Bool { points.contains { Geo.angle($0, p) < within } }
}

extension Trip {
    /// Dotted on the globe only before it starts, as on the web: a trip under way draws its route solid, like a
    /// finished one (Mark: a followed trip was dotted). `upcoming` also holds a trip that is on, for the lists.
    var notStarted: Bool { upcoming && (startsInDays ?? 0) > 0 }
}

extension Ortho {
    /// Where a lifted point of a flight bow really is, and how much of it shows: 1 on our side, less and less over the
    /// horizon, 0 from where the globe is in front of it. As Android's projectSeen.
    func projectSeen(_ lon: Double, _ lat: Double, lift: Double) -> (CGPoint, Double) {
        let l = (lon - lon0) * Geo.rad, p = lat * Geo.rad
        let cosP = cos(p)
        let x = cosP * sin(l)
        let y = cosLat0 * sin(p) - sinLat0 * cosP * cos(l)
        let near = sinLat0 * sin(p) + cosLat0 * cosP * cos(l)
        let k = 1 + lift
        return (CGPoint(x: cx + CGFloat(x * k) * r, y: cy - CGFloat(y * k) * r), bowShow(near: near, k: k))
    }
}
