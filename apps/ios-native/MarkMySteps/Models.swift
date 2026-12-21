import CoreLocation
import SwiftUI
import UIKit

/// A point as the API hands it: longitude first, then latitude.
struct LonLat: Hashable {
    var lon: Double
    var lat: Double
    init(_ lon: Double, _ lat: Double) { self.lon = lon; self.lat = lat }
    var coordinate: CLLocationCoordinate2D { CLLocationCoordinate2D(latitude: lat, longitude: lon) }
}

struct Person: Hashable {
    let initial: String
    let color: Color
    var name = ""
    var username = ""
    var userId: String? = nil
    var hasAvatar = false
    /// OWNER, MEMBER (reisgenoot) or GUEST.
    var role = "MEMBER"
    /// A companion whose phone may add to the route.
    var canTrack = true
    /// The days they were along, when not the whole trip.
    var fromDate: Date? = nil
    var toDate: Date? = nil
    /// Invited and not accepted yet: no access, not a traveller, no face on the cover.
    var pending = false

    /// Twelve clearly different hues, the same as Android and the web.
    private static let palette: [UInt32] = [
        0xE8613C, 0x5B8DEF, 0x2BB6A8, 0xD9A441, 0x7A5BD6, 0xE34B8A,
        0x4CAF50, 0x3FA7D6, 0xB5651D, 0x9C27B0, 0x00897B, 0xC0392B,
    ]

    /// One colour per person, the same on every screen and every device: the web's hash (h * 31 + c over the
    /// UTF-16 units, unsigned 32 bit), never Swift's hashValue, which differs per launch.
    static func color(for userId: String?) -> Color {
        var h: UInt32 = 0
        for unit in (userId ?? "").utf16 { h = h &* 31 &+ UInt32(unit) }
        return Color(hex: palette[Int(h % UInt32(palette.count))])
    }
}

/// How a leg is travelled.
enum Mode: String, CaseIterable, Identifiable, Hashable {
    case car, train, bus, boat, flight
    var id: String { rawValue }

    var label: String {
        switch self {
        case .car: "Auto"
        case .train: "Trein"
        case .bus: "Bus"
        case .boat: "Boot"
        case .flight: "Vlucht"
        }
    }

    var symbol: String {
        switch self {
        case .car: "car.fill"
        case .train: "tram.fill"
        case .bus: "bus.fill"
        case .boat: "ferry.fill"
        case .flight: "airplane"
        }
    }
}

/// The way there or back.
struct Leg: Hashable {
    var mode: Mode
    var from: String
    var to: String
    var km: Int
    /// The way there and back are stops on the server too.
    var serverId: String? = nil
    var flightNumber: String? = nil
    var fromAirport: String? = nil
    var toAirport: String? = nil
    /// Layovers, as airport codes, in the order flown.
    var via: [String] = []

    /// The airports of a flight: the server's fields, or in the demo the codes in from and to.
    var airportFrom: String? { fromAirport ?? (serverId == nil && mode == .flight && from.count == 3 && from == from.uppercased() ? from : nil) }
    var airportTo: String? { toAirport ?? (serverId == nil && mode == .flight && to.count == 3 && to == to.uppercased() ? to : nil) }
}

/// An outing from a stop and back the same day.
struct DayTrip: Hashable {
    let name: String
    let flag: String
    let at: LonLat
    var day: Date?
    var serverId: String? = nil
    /// The photo the owner picked for it ("Cover van ..." in the viewer); wins over the automatic one.
    var cover: String? = nil
}

/// Drawn stand-ins for photos in the demo, see Landscape.swift.
enum Landscape: Int, CaseIterable, Hashable {
    case desert, sunsetSea, snow, coast, highlands, fjord, mountains
}

/// A place on the plan, with how long the trip stays there.
struct Stop: Hashable {
    let name: String
    let flag: String
    let at: LonLat
    var nights: Int
    let dates: String
    /// How the trip got here from the stop before.
    var mode: Mode = .car
    /// The first day there, known for a stop read from a server.
    var start: Date? = nil
    /// The stop's id on the server, for saving planner changes.
    var serverId: String? = nil
    /// When the way here was flown.
    var flightNumber: String? = nil
    var fromAirport: String? = nil
    var toAirport: String? = nil
    var via: [String] = []
    var dayTrips: [DayTrip] = []
    /// The photo the owner picked for this place ("Cover van ..." in the viewer); wins over the automatic one.
    var cover: String? = nil
}

/// One trip, in the shape the API hands the app.
struct Trip: Identifiable, Hashable {
    let id: String
    let title: String
    let month: String
    let year: String
    let dates: String
    let days: Int
    let km: Int?
    let color: Color
    /// The colour as the server keeps it ("#E8613C"), when it has one.
    var colorHex: String? = nil
    /// The recorded route: what the globe draws as a line.
    let route: [LonLat]
    /// The route as the server keeps it: separate pieces, never joined into one line.
    var segments: [[LonLat]] = []
    var flights: [Flight] = []
    var stops: [Stop] = []
    var upcoming = false
    var startsInDays: Int? = nil
    var people: [Person] = []
    var extraPeople = 0
    var cover: Landscape? = nil
    var photos = 0
    var outbound: Leg? = nil
    var back: Leg? = nil
    /// You are a guest on it: it shows under Gedeeld, not as your own.
    var shared = false
    /// Everyone on the trip, guests included, for the people sheet.
    var members: [Person] = []
    var ownerId: String? = nil
    /// Set for a trip read from a server.
    var remoteId: String? = nil
    var coverId: String? = nil
    var start: Date? = nil
    /// One dot of its own on the globe instead of one at the start and one at the end (trip settings).
    var marker: LonLat? = nil
    /// Route tracking starts by itself while the trip is under way, on a phone that allowed it.
    var autoTrack = false
    /// A followed trip (see Follow.swift): photos that came after you last opened it, and a link that has ended.
    var followNew = 0
    var followGone = false
    /// The route and the flights in the order they were travelled, as the server walked them. The globe runs its
    /// light along this; without it the order is guessed from matching ends, which goes wrong when a recording
    /// starts at the airport (the Afrikatrip flew to Morocco and then lit up a line from Schiphol).
    var journey: [JourneyPart] = []
    /// Where the stops are, as the server sends them for a trip from the server (which has no named stops here).
    var stopPoints: [LonLat] = []
    /// The countries of those stops (lower case, each once), from the trip list: the countries figure before the
    /// stops are in, so it stands from the first frame on a first open too (Mark).
    var countryCodes: [String] = []

    /// Where the trip's stops are on the globe: its named stops, or else its stop points, as on the web. Without
    /// them an airport was never snapped onto its city, so Istanbul had a dot at the airport beside the one in town,
    /// and a picked trip's stops never came out.
    var stopDots: [LonLat] { stops.isEmpty ? stopPoints : stops.map(\.at) }

    struct Flight: Hashable {
        let from: LonLat
        let to: LonLat
    }

    /// One leg of a trip in travel order: a line on the ground, or a flight as [departure, layovers..., arrival].
    struct JourneyPart: Hashable {
        let flight: Bool
        let points: [LonLat]
    }

    var hasCover: Bool { cover != nil || coverId != nil }
}

/// A photo of a trip: from the server, or a drawn one in the demo.
struct Media: Identifiable, Hashable {
    let id: String
    let takenAt: Date
    let video: Bool
    /// Width over height.
    let ratio: Double
    /// How many pixels wide the file is, when the server knows: how deep it may be zoomed, before it is in.
    var width: Double? = nil
    var scene: Landscape? = nil
    /// Where it was taken, when the photo knows.
    var lat: Double? = nil
    var lon: Double? = nil
    /// Whose photo it is, and its id in their Immich, for "Openen in Immich" on your own.
    var userId: String? = nil
    var immichAssetId: String? = nil
    /// The story under the photo. `captionKnown` is whether the server sent the key at all: an older server does not,
    /// and then there is no pencil (a missing key is not the same as a null one).
    var captionKnown = false
    var caption: String? = nil
    /// The moment it was taken as the server writes it (UTC): `takenAt` is only its day. Later is also later as text.
    var takenMoment: String? = nil

    /// The moment, or the day when no more than that is known: to tell which photo is newer.
    var moment: String { takenMoment ?? PlannerRemote.isoDay(takenAt) }
}

// MARK: Geometry, ported from Globe.kt

enum Geo {
    static let rad = Double.pi / 180

    /// The angle between two points on the sphere, in degrees.
    static func angle(_ a: LonLat, _ b: LonLat) -> Double {
        let p1 = a.lat * rad, p2 = b.lat * rad
        let d = sin(p1) * sin(p2) + cos(p1) * cos(p2) * cos((b.lon - a.lon) * rad)
        return acos(min(1, max(-1, d))) / rad
    }

    static func greatCircle(_ a: LonLat, _ b: LonLat, steps: Int) -> [LonLat] {
        let l1 = a.lon * rad, p1 = a.lat * rad, l2 = b.lon * rad, p2 = b.lat * rad
        let v1 = (cos(p1) * cos(l1), cos(p1) * sin(l1), sin(p1))
        let v2 = (cos(p2) * cos(l2), cos(p2) * sin(l2), sin(p2))
        let omega = acos(min(1, max(-1, v1.0 * v2.0 + v1.1 * v2.1 + v1.2 * v2.2)))
        if omega < 1e-6 { return [a, b] }
        return (0...steps).map { i in
            let t = Double(i) / Double(steps)
            let s1 = sin((1 - t) * omega) / sin(omega)
            let s2 = sin(t * omega) / sin(omega)
            let x = s1 * v1.0 + s2 * v2.0, y = s1 * v1.1 + s2 * v2.1, z = s1 * v1.2 + s2 * v2.2
            return LonLat(atan2(y, x) / rad, atan2(z, (x * x + y * y).squareRoot()) / rad)
        }
    }

    /// legibleColor(): nudged into a readable range on a light or dark background. `darkFloor` is the least
    /// lightness in dark: small text needs more than a line on the map does.
    static func legible(_ color: Color, dark: Bool, darkFloor: CGFloat = 0.50) -> Color {
        var r: CGFloat = 0, g: CGFloat = 0, b: CGFloat = 0, a: CGFloat = 0
        UIColor(color).getRed(&r, green: &g, blue: &b, alpha: &a)
        let mx = max(r, g, b), mn = min(r, g, b)
        let l = (mx + mn) / 2
        var h: CGFloat = 0, s: CGFloat = 0
        let d = mx - mn
        if d != 0 {
            s = d / (1 - abs(2 * l - 1))
            if mx == r { h = ((g - b) / d).truncatingRemainder(dividingBy: 6) }
            else if mx == g { h = (b - r) / d + 2 }
            else { h = (r - g) / d + 4 }
            h *= 60
            if h < 0 { h += 360 }
        }
        let s2 = min(0.96, max(s, 0.48))
        let l2 = dark ? min(max(0.80, darkFloor), max(l, darkFloor)) : max(0.26, min(l, 0.54))
        return hsl(h, s2, l2)
    }

    private static func hsl(_ h: CGFloat, _ s: CGFloat, _ l: CGFloat) -> Color {
        let c = (1 - abs(2 * l - 1)) * s
        let x = c * (1 - abs((h / 60).truncatingRemainder(dividingBy: 2) - 1))
        let m = l - c / 2
        let (r, g, b): (CGFloat, CGFloat, CGFloat) = switch h {
        case ..<60: (c, x, 0)
        case ..<120: (x, c, 0)
        case ..<180: (0, c, x)
        case ..<240: (0, x, c)
        case ..<300: (x, 0, c)
        default: (c, 0, x)
        }
        return Color(red: r + m, green: g + m, blue: b + m)
    }
}

/// The trip's route cut where a jump is flown or nothing was recorded, as the
/// web's splitTrack does: each server segment on its own, a hop of more than
/// 400 km cut out; a planned flight gets its arc, a hole too big for the ground
/// gets one too, anything else is a straight dashed gap.
extension Trip {
    /// Today falls between its first and its last day. `upcoming` alone also says so of a trip still to begin.
    var underWay: Bool { upcoming && startsInDays == nil }

    static let flightKm = 400.0
    static let intercontinentalKm = 1800.0

    struct Pieces {
        var runs: [[LonLat]] = []
        var gaps: [(LonLat, LonLat)] = []
        var bows: [(LonLat, LonLat)] = []
        var airports: [LonLat] = []
    }

    /// The pieces of route to draw: the server's segments, or the demo's one line.
    var routePieces: [[LonLat]] { segments.isEmpty ? (route.count >= 2 ? [route] : []) : segments }

    var pieces: Pieces {
        var out = Pieces()
        for segment in routePieces {
            var run: [LonLat] = segment.first.map { [$0] } ?? []
            for i in segment.indices.dropFirst() {
                let a = segment[i - 1], b = segment[i]
                let km = Geo.km(a, b)
                let flown = flights.contains { f in
                    (Geo.angle(f.from, a) < 1.2 && Geo.angle(f.to, b) < 1.2) || (Geo.angle(f.from, b) < 1.2 && Geo.angle(f.to, a) < 1.2)
                }
                if km > Trip.flightKm || flown {
                    if run.count >= 2 { out.runs.append(run) }
                    if flown {
                        // The plan draws this one.
                    } else if km > Trip.intercontinentalKm {
                        out.bows.append((a, b))
                    } else {
                        out.gaps.append((a, b))
                    }
                    run = [b]
                } else {
                    run.append(b)
                }
            }
            if run.count >= 2 { out.runs.append(run) }
        }
        // There and back between the same airports is one bow, not two on top of each other (with their dashes out
        // of step they read as one thick line); both bow the same way, to the north.
        for f in flights where !out.bows.contains(where: { b in
            (Geo.km(b.0, f.from) < 30 && Geo.km(b.1, f.to) < 30) || (Geo.km(b.0, f.to) < 30 && Geo.km(b.1, f.from) < 30)
        }) {
            out.bows.append((f.from, f.to))
        }
        // A small grey airport dot where a flight starts or ends, unless a stop's own pin is already there (within
        // 55 km), so the bow never starts out of nowhere.
        var ends: [LonLat] = []
        for b in out.bows {
            for p in [b.0, b.1] where !ends.contains(where: { Geo.km($0, p) < 1 }) && !stops.contains(where: { Geo.km($0.at, p) <= 55 }) {
                ends.append(p)
            }
        }
        out.airports = ends
        return out
    }
}

extension Geo {
    static func km(_ a: LonLat, _ b: LonLat) -> Double { angle(a, b) * rad * 6371 }

    /// A part of the world in Mercator units (0...1 across and down), for the dashes in and around the view.
    struct Area: Equatable {
        var x0: Double, y0: Double, x1: Double, y1: Double
        func contains(_ p: (Double, Double)) -> Bool { p.0 >= x0 && p.0 <= x1 && p.1 >= y0 && p.1 <= y1 }
    }

    static func mercator(_ p: LonLat) -> (Double, Double) {
        let s = sin(max(min(p.lat, 85.05), -85.05) * .pi / 180)
        return ((p.lon + 180) / 360, 0.5 - log((1 + s) / (1 - s)) / (4 * .pi))
    }

    static func unmercator(_ x: Double, _ y: Double) -> LonLat {
        LonLat(x * 360 - 180, atan(sinh(.pi * (1 - 2 * y))) * 180 / .pi)
    }

    /// A dashed line as short lines of its own: each `dash` points long with `gap` points between them, at a zoom
    /// where the world is 512 · 2^zoom points wide, counted from the line's start so they stay put while you pan.
    /// MapKit draws a dashed line blurred and some three times too thick (Mark: the flights), a short plain line
    /// sharp and as thin as asked. Only the dashes in `area` are kept, and never more than `limit`.
    static func dashes(_ line: [LonLat], dash: Double, gap: Double, zoom: Double, area: Area? = nil, limit: Int = 900) -> [[LonLat]] {
        guard line.count > 1, dash > 0, gap >= 0 else { return [] }
        let k = 512 * pow(2, zoom)
        let pts = line.map(mercator)
        var out: [[LonLat]] = []
        var on = true
        var left = dash
        var current: [(Double, Double)] = []
        func finish() {
            defer { current = [] }
            guard current.count > 1 else { return }
            if let area, !current.contains(where: area.contains) { return }
            out.append(current.map { unmercator($0.0, $0.1) })
        }
        for i in 0..<(pts.count - 1) {
            var a = pts[i]
            let b = pts[i + 1]
            // A step across the date line is not a step across the world.
            if abs(b.0 - a.0) > 0.5 { finish(); continue }
            var rest = hypot(b.0 - a.0, b.1 - a.1) * k
            while rest > 1e-9 {
                let step = min(left, rest)
                let t = step / rest
                let p = (a.0 + (b.0 - a.0) * t, a.1 + (b.1 - a.1) * t)
                if on {
                    if current.isEmpty { current.append(a) }
                    current.append(p)
                }
                a = p
                rest -= step
                left -= step
                if left <= 1e-9 {
                    if on { finish(); if out.count >= limit { return out } }
                    on.toggle()
                    left = on ? dash : gap
                }
            }
        }
        if on { finish() }
        return out
    }

    /// A flight as the web draws it (lib/arc.ts flightArc): a great circle, bowed
    /// away from the ground in Mercator space, more for a long flight, always northward.
    static func flightArc(_ from: LonLat, _ to: LonLat, steps: Int = 48) -> [LonLat] {
        let deg = 1 / rad
        let lon1 = from.lon * rad, lat1 = from.lat * rad, lon2 = to.lon * rad, lat2 = to.lat * rad
        let h = pow(sin((lat2 - lat1) / 2), 2) + cos(lat1) * cos(lat2) * pow(sin((lon2 - lon1) / 2), 2)
        let d = 2 * asin(min(1, h.squareRoot()))
        // The same spot, or the exact other side of the earth (a mistyped airport): sin(d) is zero there and the
        // arc below would divide by it, giving NaN points for the map.
        if d < 1e-9 || abs(d - .pi) < 1e-6 { return [from, to] }
        var base: [(Double, Double)] = (0...steps).map { i in
            let f = Double(i) / Double(steps)
            let a = sin((1 - f) * d) / sin(d), b = sin(f * d) / sin(d)
            let x = a * cos(lat1) * cos(lon1) + b * cos(lat2) * cos(lon2)
            let y = a * cos(lat1) * sin(lon1) + b * cos(lat2) * sin(lon2)
            let z = a * sin(lat1) + b * sin(lat2)
            return (atan2(y, x) * deg, atan2(z, (x * x + y * y).squareRoot()) * deg)
        }
        // Unwrapped, or a flight over the date line is drawn back across the whole map.
        for i in base.indices.dropFirst() {
            while base[i].0 - base[i - 1].0 > 180 { base[i].0 -= 360 }
            while base[i].0 - base[i - 1].0 < -180 { base[i].0 += 360 }
        }
        func mercY(_ lat: Double) -> Double { log(tan(.pi / 4 + max(-85, min(85, lat)) * rad / 2)) * deg }
        func unmercY(_ y: Double) -> Double { (2 * atan(exp(y * rad)) - .pi / 2) * deg }
        let ax = base[0].0, ay = mercY(base[0].1), bx = base[steps].0, by = mercY(base[steps].1)
        let chord = max(1e-9, ((bx - ax) * (bx - ax) + (by - ay) * (by - ay)).squareRoot())
        var nx = -(by - ay) / chord, ny = (bx - ax) / chord
        if ny < 0 { nx = -nx; ny = -ny }
        let bow = chord * (0.06 + 0.16 * min(1, (d * deg) / 70))
        return base.enumerated().map { i, p in
            let k = bow * sin(.pi * Double(i) / Double(steps))
            return LonLat(p.0 + nx * k, unmercY(mercY(p.1) + ny * k))
        }
    }
}
