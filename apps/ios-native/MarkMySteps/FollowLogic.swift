import CryptoKit
import Foundation

/*
 * The pure rules of following a trip without an account (docs/VOLGEN.md): the follow key, the ids, reading a
 * link, which request belongs to which part of the share API, and when a notification is due. Foundation and
 * CryptoKit only, so Tests/run-follow-logic.sh can check it without the app or a simulator.
 */
enum FollowLogic {
    /// Every trip and photo id of a followed trip starts with this; nothing else in the app does.
    nonisolated static let prefix = "follow~"

    /// The first 12 hex characters of SHA-256 of "<base>|<slug>".
    nonisolated static func key(base: String, slug: String) -> String {
        let digest = SHA256.hash(data: Data("\(base)|\(slug)".utf8))
        return String(digest.map { String(format: "%02x", $0) }.joined().prefix(12))
    }

    // MARK: Ids

    nonisolated static func tripId(_ key: String) -> String { prefix + key }

    nonisolated static func mediaId(_ key: String, _ raw: String) -> String { prefix + key + "~" + raw }

    nonisolated static func isFollowId(_ id: String) -> Bool { id.hasPrefix(prefix) }

    nonisolated private static func isKey(_ s: Substring) -> Bool {
        s.count == 12 && s.allSatisfy { $0.isASCII && ($0.isNumber || ("a"..."f").contains($0)) }
    }

    /// "follow~k" or "follow~k~photo": the key, and the photo's own id on the share link. Never splits on every "~",
    /// so a photo id may contain one itself.
    nonisolated static func parseId(_ id: String) -> (key: String, media: String?)? {
        guard id.hasPrefix(prefix) else { return nil }
        let rest = id.dropFirst(prefix.count)
        let key = rest.prefix(12)
        guard isKey(key) else { return nil }
        let tail = rest.dropFirst(12)
        if tail.isEmpty { return (String(key), nil) }
        guard tail.hasPrefix("~"), tail.count > 1 else { return nil }
        return (String(key), String(tail.dropFirst()))
    }

    /// A request path that mentions a followed trip or photo anywhere: it never goes to the user's own server.
    nonisolated static func concerns(_ path: String) -> Bool { path.contains(prefix) }

    // MARK: Links

    struct Link: Equatable {
        let base: String
        let slug: String
    }

    /// Plain http only on the local network, as App Transport Security allows it.
    nonisolated static func isLocalHost(_ host: String) -> Bool {
        let h = host.lowercased()
        if h == "localhost" || h == "::1" || h == "[::1]" || h.hasSuffix(".local") || h.hasSuffix(".localhost") { return true }
        let parts = h.split(separator: ".").compactMap { Int($0) }
        guard parts.count == 4, h.split(separator: ".").count == 4, parts.allSatisfy({ (0...255).contains($0) }) else { return false }
        return parts[0] == 127 || parts[0] == 10 || (parts[0] == 192 && parts[1] == 168) || (parts[0] == 172 && (16...31).contains(parts[1]))
    }

    nonisolated private static func validSlug(_ s: String) -> Bool {
        !s.isEmpty && s.count <= 100 && s.allSatisfy { $0.isASCII && ($0.isLetter || $0.isNumber || $0 == "-" || $0 == "_") }
    }

    /// One address: https://host/s/slug, or markmysteps://follow?link=<that, url-encoded>. Nil for anything else.
    nonisolated static func parseURL(_ text: String) -> Link? {
        guard let c = URLComponents(string: text), let scheme = c.scheme?.lowercased() else { return nil }
        if scheme == "markmysteps" {
            guard c.host?.lowercased() == "follow", let inner = c.queryItems?.first(where: { $0.name == "link" })?.value else { return nil }
            // The inner address is a plain link; a custom address inside a custom address is nothing.
            guard let again = URLComponents(string: inner.trimmingCharacters(in: .whitespacesAndNewlines)),
                  again.scheme?.lowercased() != "markmysteps" else { return nil }
            return parseURL(inner.trimmingCharacters(in: .whitespacesAndNewlines))
        }
        guard scheme == "https" || scheme == "http", let host = c.host?.lowercased(), !host.isEmpty else { return nil }
        let segments = c.path.split(separator: "/", omittingEmptySubsequences: true).map(String.init)
        guard segments.count == 2, segments[0] == "s", validSlug(segments[1]) else { return nil }
        let local = isLocalHost(host)
        // Plain http from anywhere else is asked for over https.
        let useScheme = scheme == "http" && !local ? "https" : scheme
        var base = "\(useScheme)://\(host.contains(":") && !host.hasPrefix("[") ? "[\(host)]" : host)"
        if let port = c.port, !(useScheme == "https" && port == 443), !(useScheme == "http" && port == 80) { base += ":\(port)" }
        return Link(base: base, slug: segments[1])
    }

    /// The first trip link in a text that may hold words around it ("Kijk mee: https://x.nl/s/abc, leuk hè").
    nonisolated static func parseLink(_ text: String) -> Link? {
        let trimmed = text.trimmingCharacters(in: .whitespacesAndNewlines)
        if let direct = parseURL(trimmed) { return direct }
        let ns = trimmed as NSString
        if let regex = try? NSRegularExpression(pattern: "[A-Za-z][A-Za-z0-9+.\\-]*://[^\\s<>\"']+") {
            for m in regex.matches(in: trimmed, range: NSRange(location: 0, length: ns.length)) {
                var candidate = ns.substring(with: m.range)
                // Punctuation that ended the sentence is not part of the address.
                while let last = candidate.last, ".,;:!?)]}>".contains(last) { candidate.removeLast() }
                if let link = parseURL(candidate) { return link }
            }
        }
        // Typed by hand without the scheme: host.nl/s/abc.
        if !trimmed.contains("://"),
           let regex = try? NSRegularExpression(pattern: "(?<![A-Za-z0-9.\\-])([A-Za-z0-9][A-Za-z0-9.\\-]*\\.[A-Za-z]{2,}(?::[0-9]+)?/s/[A-Za-z0-9_\\-]+)(?![A-Za-z0-9_/%\\-])"),
           let m = regex.firstMatch(in: trimmed, range: NSRange(location: 0, length: ns.length)) {
            return parseURL("https://" + ns.substring(with: m.range(at: 1)))
        }
        return nil
    }

    /// The same link on the server's own lasting address (SERVER_URL, which the share API names): followed there, a
    /// trip keeps coming in when the domain of the link itself goes (Mark). The link as it is without one.
    nonisolated static func home(_ link: Link, server: String?) -> Link {
        guard var s = server?.trimmingCharacters(in: .whitespacesAndNewlines), s.lowercased().hasPrefix("https://") else { return link }
        while s.hasSuffix("/") { s.removeLast() }
        return parseURL(s + "/s/" + link.slug) ?? link
    }

    /// What a link takes to share again: the link as it came in.
    nonisolated static func shareURL(base: String, slug: String) -> String { "\(base)/s/\(slug)" }

    // MARK: Requests

    /// The part of the share API (<base>/api/share/<slug>/...) an app request stands for.
    enum Route: Equatable {
        case trip, media, stops, days, notes, comments, reactions
        case route(day: String?)
        case addMediaComment(media: String)
        case addDayComment(day: String)
        case setMediaReaction(media: String)
        case setCommentReaction(comment: String)
        case image(media: String, size: String)
        case videoURL(media: String)
    }

    /// The route of a request on a followed trip, or nil when the follow backend does not know it. Nil is never
    /// sent anywhere: it fails closed.
    nonisolated static func classify(method: String, path full: String) -> (key: String, route: Route)? {
        let parts = full.split(separator: "?", maxSplits: 1, omittingEmptySubsequences: false)
        let path = String(parts.first ?? "")
        let query = parts.count > 1 ? String(parts[1]) : ""
        func param(_ name: String) -> String? {
            query.split(separator: "&").compactMap { pair -> String? in
                let kv = pair.split(separator: "=", maxSplits: 1, omittingEmptySubsequences: false)
                return kv.count == 2 && kv[0] == name ? String(kv[1]).removingPercentEncoding : nil
            }.first
        }
        let c = path.split(separator: "/", omittingEmptySubsequences: true).map(String.init)
        guard c.count >= 3, c[0] == "api" else { return nil }
        let m = method.uppercased()
        if c[1] == "media", c.count == 4, let id = parseId(c[2]), let media = id.media, m == "GET" {
            switch c[3] {
            case "thumbnail":
                let size = param("size") ?? "thumbnail"
                guard ["thumbnail", "preview", "original"].contains(size) else { return nil }
                return (id.key, .image(media: media, size: size))
            case "video-url": return (id.key, .videoURL(media: media))
            default: return nil
            }
        }
        guard c[1] == "trips", let id = parseId(c[2]), id.media == nil else { return nil }
        let key = id.key
        let rest = Array(c.dropFirst(3))
        switch (m, rest.count) {
        case ("GET", 0): return (key, .trip)
        case ("GET", 1):
            switch rest[0] {
            case "media": return (key, .media)
            case "stops": return (key, .stops)
            case "days": return (key, .days)
            case "notes": return (key, .notes)
            case "comments": return (key, .comments)
            case "reactions": return (key, .reactions)
            case "route": return (key, .route(day: param("day")))
            default: return nil
            }
        case ("POST", 3):
            guard rest[2] == "comments" else { return nil }
            if rest[0] == "media", let mid = parseId(rest[1]), mid.key == key, let raw = mid.media { return (key, .addMediaComment(media: raw)) }
            if rest[0] == "days", rest[1].count == 10 { return (key, .addDayComment(day: rest[1])) }
            return nil
        case ("PUT", 3):
            guard rest[2] == "reaction" else { return nil }
            if rest[0] == "media", let mid = parseId(rest[1]), mid.key == key, let raw = mid.media { return (key, .setMediaReaction(media: raw)) }
            if rest[0] == "comments", !rest[1].isEmpty { return (key, .setCommentReaction(comment: rest[1])) }
            return nil
        default: return nil
        }
    }

    // MARK: Notifications and badges

    /// When a check finds `count` photos: a notification for the photos new since the last notification or since the
    /// trip was opened, and the notified count to keep. A count that fell (photos removed) lowers it, so the next
    /// new photo is told about again.
    nonisolated static func notifyDecision(count: Int, seen: Int, notified: Int) -> (notify: Int?, notified: Int) {
        if count > notified && count > seen { return (count - max(notified, seen), count) }
        return (nil, min(notified, count))
    }

    nonisolated static func notificationText(_ n: Int) -> String { n == 1 ? "1 nieuwe foto" : "\(n) nieuwe foto's" }

    /// Whether the clipboard is worth asking about: it holds something link-like, and it is not the clipboard that was
    /// already dealt with (followed, or "Niet nu"). Decided without reading it, so no paste notice comes up.
    nonisolated static func offerClipboard(hasLink: Bool, changeCount: Int, lastHandled: Int?) -> Bool {
        hasLink && changeCount != lastHandled
    }

    /// The "<n> nieuw" on a card: photos beyond those seen when the trip was last opened.
    nonisolated static func newCount(count: Int?, seen: Int) -> Int { max(0, (count ?? 0) - seen) }
}

/// Where a followed trip is today and how its line is kept small, ported from Android's FollowNow. The place is
/// chosen exactly as the share page does (SharePage.tsx nowPlace), so the app and the web never name a different
/// town on the same day. Dates are yyyy-mm-dd strings, so they compare as text.
enum FollowNow {
    /// One located stop as kept with a followed trip; `child` marks a day trip from a stop.
    struct Place: Codable, Hashable, Sendable {
        var name: String
        var lon: Double
        var lat: Double
        var from: String
        var to: String
        var dayTrip: String?
        var child: Bool
    }

    /// One of the newest photos of a followed trip as kept with it; where it was taken, if known.
    struct Photo: Codable, Hashable, Sendable {
        var id: String
        var takenAt: String
        var lon: Double?
        var lat: Double?
    }

    /// The travel legs of a trip, not places (the app's own leg names).
    nonisolated private static let legs: Set<String> = ["Heenreis", "Terugreis", "Heenvlucht", "Terugvlucht"]

    nonisolated static func isLeg(_ name: String) -> Bool { legs.contains(name) }

    /// Today's day trip, else the place they sleep tonight, else the last place they reached.
    nonisolated static func place(_ stops: [Place], today: String) -> Place? {
        let located = stops.filter { !legs.contains($0.name) }
        return located.first { $0.child && ($0.dayTrip.flatMap { $0.isEmpty ? nil : $0 } ?? $0.from) == today }
            ?? located.first { !$0.child && $0.from <= today && today < $0.to }
            ?? located.last { !$0.child && $0.from <= today }
    }

    /// Which day of the trip today is and how many it has, only while it is on.
    nonisolated static func day(start: String, end: String, today: String) -> (day: Int, of: Int)? {
        guard let s = ordinal(start), let e = ordinal(end), let t = ordinal(today), t >= s, t <= e else { return nil }
        return (t - s + 1, e - s + 1)
    }

    /// Days since a fixed point for "yyyy-mm-dd" (a civil date, no time zone in it), or nil for anything else.
    nonisolated private static func ordinal(_ s: String) -> Int? {
        let parts = s.prefix(10).split(separator: "-").compactMap { Int($0) }
        guard parts.count == 3, s.count >= 10 else { return nil }
        var c = DateComponents()
        c.year = parts[0]; c.month = parts[1]; c.day = parts[2]
        var cal = Calendar(identifier: .gregorian)
        cal.timeZone = TimeZone(identifier: "UTC") ?? .gmt
        guard let d = cal.date(from: c) else { return nil }
        return Int((d.timeIntervalSinceReferenceDate / 86400).rounded())
    }

    /// At most `max` points of a line, evenly picked with both ends kept: plenty for the globe, small to keep.
    nonisolated static func thin<T>(_ points: [T], max: Int) -> [T] {
        if points.count <= max || max < 2 { return points }
        let step = Double(points.count - 1) / Double(max - 1)
        return (0..<max).map { points[Swift.min(Int((Double($0) * step).rounded()), points.count - 1)] }
    }
}
