import SwiftUI
import UserNotifications

/*
 * Following a trip without an account (docs/VOLGEN.md). A follow belongs to this phone, not to an account: it
 * survives signing out. FollowStore keeps the follows, FollowBackend answers every request that carries a
 * `follow~` id by calling the share API of that follow (never the user's own server), and FollowFlow is the one
 * way in for a link (pasted, opened as markmysteps://follow or as a Universal Link).
 */

/// One followed trip, as kept on the phone. The link's password is not in here: it lives in the Keychain.
nonisolated struct FollowRecord: Codable, Sendable, Identifiable, Hashable {
    var key: String
    var base: String
    var slug: String
    var url: String
    var token: String?
    var tokenAt: Date?
    var hasPassword: Bool
    var title: String
    /// The cover's own id on the share link (the app's id puts `follow~<key>~` in front).
    var coverId: String?
    var startDate: String?
    var endDate: String?
    var color: String?
    var addedAt: Date
    var seenCount: Int
    var seenTakenAt: String?
    var notifiedCount: Int
    /// The last photo count seen from the server, so the "n nieuw" badge shows before the network answers.
    var knownCount: Int?
    var gone: Bool
    /// The owner's name on the link, for "<Owner> is nu in <Place>" on the guest home.
    var ownerName: String? = nil
    /// The owner's line, thinned to about 600 points in all (FollowNow.thin): what the guest home's globe draws. Android: route.
    var route: [[[Double]]]? = nil
    /// The located stops, small: the dots on the globe and where they are today. Android: stops.
    var stops: [FollowNow.Place]? = nil
    /// The 12 newest photos, newest first: the strip of "Nu onderweg". Android: recent.
    var recent: [FollowNow.Photo]? = nil
    /// When route, stops and photos were last read: again only after some hours, not on every look.
    var shapeAt: Date? = nil

    var id: String { FollowLogic.tripId(key) }
}

/// Whether this phone is used as a guest: no account, only followed trips.
enum Guest {
    static var on: Bool {
        get { UserDefaults.standard.bool(forKey: "guest") }
        set { UserDefaults.standard.set(newValue, forKey: "guest") }
    }
}

extension Trip {
    var isFollowed: Bool { FollowLogic.isFollowId(id) }
    var followKey: String? { FollowLogic.parseId(id)?.key }
}

/// The follows of this phone. They are kept in UserDefaults (JSON), so signing out never touches them.
@Observable
final class FollowStore {
    static let shared = FollowStore()

    private(set) var records: [FollowRecord] {
        didSet { persist() }
    }
    /// Follows whose link password no longer works: opening them asks for it again.
    var needsPassword: Set<String> = []
    /// Counts up when a password worked again: the photos that stayed empty for want of it are asked for at once.
    private(set) var unlocks = 0
    /// Someone asks a trip to be opened (a link, a notification): the home screen goes to it.
    var openRequest: String?
    private var renewing: [String: Task<String, Error>] = [:]

    private init() {
        let data = UserDefaults.standard.data(forKey: "follows") ?? Data()
        records = (try? JSONDecoder().decode([FollowRecord].self, from: data)) ?? []
    }

    private func persist() {
        UserDefaults.standard.set(try? JSONEncoder().encode(records), forKey: "follows")
    }

    func record(_ key: String) -> FollowRecord? { records.first { $0.key == key } }

    var hasActive: Bool { records.contains { !$0.gone } }

    /// Newest follow first, as cards for the homepage.
    var trips: [Trip] { records.sorted { $0.addedAt > $1.addedAt }.compactMap(trip) }

    func trip(id: String) -> Trip? {
        guard let key = FollowLogic.parseId(id)?.key, let r = record(key) else { return nil }
        return trip(r)
    }

    private static let palette = ["#E8613C", "#2BB6A8", "#D08A2A", "#7A5BD6", "#E34B8A", "#5B8DEF", "#C9772E", "#7DA7D9"]

    private static func isoDay(_ d: Date) -> String { PlannerRemote.isoDay(d) }

    /// The card's trip: what the record knows (title, dates, colour, cover) in the shape of any other trip.
    private func trip(_ r: FollowRecord) -> Trip? {
        let today = Self.isoDay(Today.date)
        var o: [String: Any] = [
            "id": r.id, "title": r.title, "startDate": r.startDate ?? today, "endDate": r.endDate ?? r.startDate ?? today,
            "color": r.color ?? Self.palette[(Int(r.key.prefix(2), radix: 16) ?? 0) % Self.palette.count],
        ]
        if let c = r.coverId, !c.isEmpty { o["resolvedCoverId"] = FollowLogic.mediaId(r.key, c) }
        // The line and the stop dots, as the trip list gives them for your own trips: the guest's globe draws them.
        if let route = r.route, !route.isEmpty { o["routePath"] = route }
        o["stopPoints"] = (r.stops ?? []).filter { !$0.child && !FollowNow.isLeg($0.name) }.map { [$0.lon, $0.lat] }
        return Self.build(o, record: r)
    }

    /// One trip object (the app's own shape, see FollowBackend.tripObject) as a Trip, never as one of your own.
    static func build(_ object: [String: Any], record r: FollowRecord?) -> Trip? {
        guard let data = try? JSONSerialization.data(withJSONObject: [object]), var t = Remote.parseTrips(data, me: "").first else { return nil }
        t.remoteId = t.id
        t.shared = false
        t.ownerId = nil
        t.autoTrack = false
        t.marker = nil
        if let r {
            t.followNew = r.gone ? 0 : FollowLogic.newCount(count: r.knownCount, seen: r.seenCount)
            t.followGone = r.gone
            t.photos = r.knownCount ?? 0
        }
        return t
    }

    func update(_ key: String, _ change: (inout FollowRecord) -> Void) {
        guard let i = records.firstIndex(where: { $0.key == key }) else { return }
        var r = records[i]
        change(&r)
        if r != records[i] { records[i] = r }
    }

    func add(_ r: FollowRecord) {
        records.removeAll { $0.key == r.key }
        records.append(r)
    }

    /// The server of the trip followed last: whoever came in through a share link signs in there without typing it.
    var lastServer: String? { records.last.map(\.base).flatMap { $0.isEmpty ? nil : $0 } }

    /// Takes a follow away with its link password and its kept photos. Opening the link again brings it back.
    func remove(_ key: String) {
        guard let r = record(key) else { return }
        records.removeAll { $0.key == key }
        needsPassword.remove(key)
        Keychain.set(Self.passwordAccount(key), nil)
        CardSizes.shared.set(r.id, nil)
        TripKeep.forget(r.id)
        OpenedTrips.shared.forget(r.id)
        Task.detached(priority: .utility) { PhotoDisk.removeFollow(key); Originals.clear() }
    }

    /// The trip was opened and its photos counted: nothing counts as new until more come.
    func markSeen(_ key: String, count: Int, latestTakenAt: String?) {
        update(key) {
            $0.seenCount = count
            $0.seenTakenAt = latestTakenAt
            $0.knownCount = count
            // What was told about is seen now; the next photo tells again.
            $0.notifiedCount = min($0.notifiedCount, count)
        }
    }

    // MARK: Password, reactions, name

    nonisolated static func passwordAccount(_ key: String) -> String { "follow.pw." + key }

    /// One random key per install: who a guest is when liking on a share link.
    var reactorKey: String {
        if let k = UserDefaults.standard.string(forKey: "follow.reactor"), k.count >= 16 { return k }
        let k = UUID().uuidString
        UserDefaults.standard.set(k, forKey: "follow.reactor")
        return k
    }

    /// The name comments are written under, asked once.
    var guestName: String? {
        get { UserDefaults.standard.string(forKey: "follow.guestName").flatMap { $0.isEmpty ? nil : $0 } }
        set { UserDefaults.standard.set(newValue?.trimmingCharacters(in: .whitespacesAndNewlines), forKey: "follow.guestName") }
    }

    // MARK: Token

    /// A session token that is still good: one younger than 6 days, else a new one.
    func token(_ key: String) async throws -> String {
        guard let r = record(key) else { throw Api.Failure(message: "Je volgt deze reis niet meer") }
        // A session the server refused (the link's password changed) is not used again.
        if !needsPassword.contains(key), let t = r.token, let at = r.tokenAt, Date().timeIntervalSince(at) < 6 * 86400 { return t }
        return try await renewToken(key)
    }

    /// A new session, quietly, with the password kept for it when the link has one; one at a time per follow.
    func renewToken(_ key: String) async throws -> String {
        if let task = renewing[key] { return try await task.value }
        let task = Task<String, Error> { try await self.newSession(key) }
        renewing[key] = task
        defer { renewing[key] = nil }
        return try await task.value
    }

    private func newSession(_ key: String) async throws -> String {
        guard let r = record(key) else { throw Api.Failure(message: "Je volgt deze reis niet meer") }
        let password = r.hasPassword ? Keychain.get(Self.passwordAccount(key)) : nil
        if r.hasPassword && password == nil {
            needsPassword.insert(key)
            throw Api.Failure(message: "Deze reis heeft een wachtwoord", status: 401)
        }
        do {
            let token = try await FollowBackend.session(base: r.base, slug: r.slug, password: password)
            update(key) { $0.token = token; $0.tokenAt = Date(); $0.gone = false }
            needsPassword.remove(key)
            return token
        } catch let failure as Api.Failure {
            if failure.status == 404 { update(key) { $0.gone = true } }
            else if failure.status == 401 {
                // Another password now, or one where there was none. The kept one goes: tried again by itself it used up
                // the ten tries the server gives and locked the link for everybody who follows it.
                Keychain.set(Self.passwordAccount(key), nil)
                update(key) { $0.hasPassword = true }
                needsPassword.insert(key)
            } else if failure.status == 403 { needsPassword.insert(key) }
            throw failure
        }
    }

    /// A new password for a follow whose old one stopped working. Nil when it worked, else what to say.
    func unlock(_ key: String, password: String) async -> String? {
        guard record(key) != nil else { return "Je volgt deze reis niet meer" }
        Keychain.set(Self.passwordAccount(key), password)
        update(key) { $0.hasPassword = true }
        do {
            _ = try await renewToken(key)
            unlocks += 1
            return nil
        } catch let failure as Api.Failure {
            return failure.status == 401 || failure.status == 403 ? "Verkeerd wachtwoord" : failure.message
        } catch {
            return "Kan de server niet bereiken"
        }
    }

    // MARK: Looking again

    /// The card's facts from the share link again, and the photo count for the badge. A link that has ended
    /// (404) is marked `gone`; no connection changes nothing.
    func refresh(_ key: String) async {
        guard record(key) != nil else { return }
        let before = record(key)?.knownCount
        do {
            let t = try await FollowBackend.tripMeta(key)
            update(key) { r in
                r.title = (t["title"] as? String).flatMap { $0.isEmpty ? nil : $0 } ?? r.title
                r.coverId = (t["resolvedCoverId"] as? String).flatMap { $0.isEmpty ? nil : $0 }
                r.startDate = (t["startDate"] as? String).map { String($0.prefix(10)) } ?? r.startDate
                r.endDate = (t["endDate"] as? String).map { String($0.prefix(10)) } ?? r.endDate
                r.color = (t["color"] as? String) ?? r.color
                let owner = (t["members"] as? [[String: Any]])?.first { $0["role"] as? String == "OWNER" }
                if let name = (owner?["user"] as? [String: Any])?["displayName"] as? String, !name.isEmpty { r.ownerName = name }
                r.gone = false
            }
        } catch let failure as Api.Failure where failure.status == 404 {
            update(key) { $0.gone = true }
            return
        } catch {
            return
        }
        if let latest = try? await FollowBackend.latest(key) { update(key) { $0.knownCount = latest.count } }
        // The line, stops and newest photos for the guest home: straight away when photos came in or are missing,
        // else every few hours while the trip goes on. A failure changes nothing.
        guard let r = record(key) else { return }
        let grew = before != nil && r.knownCount != before
        let old = r.shapeAt.map { Date().timeIntervalSince($0) > 4 * 3600 } ?? true
        if grew || old || ((r.recent ?? []).isEmpty && (r.knownCount ?? 0) > 0) {
            if let shape = try? await FollowBackend.shape(key) {
                update(key) { $0.route = shape.route; $0.stops = shape.stops; $0.recent = shape.recent; $0.shapeAt = Date() }
            }
        }
    }

    func refreshAll() async {
        for r in records { await refresh(r.key) }
    }
}

extension Notices {
    /// A trip someone follows came up in a notification: tapping it opens the app on that trip.
    nonisolated static let followKey = "follow"
}

// MARK: The backend

/// Answers the requests of a followed trip from its share link, in the shapes the app's own models read. Whatever it
/// does not know it refuses on the spot: such a request is never sent to the user's own server.
enum FollowBackend {
    static let denied = "Dat kan niet bij een reis die je volgt"

    private static func refusal() -> Api.Failure { Api.Failure(message: denied) }

    // MARK: Entry points (called from Api)

    /// Any request with a follow id in its path: JSON for the app's models, or the picture's bytes.
    static func data(_ method: String, _ path: String, body: [String: Any]?) async throws -> Data {
        guard let (key, route) = FollowLogic.classify(method: method, path: path) else { throw refusal() }
        // Test mode (-dryRun YES) keeps every write on the phone, as it does for the own server.
        if method.uppercased() != "GET" && Api.dryRun {
            Api.log.notice("MmsDryRun \(method, privacy: .public) follow route not sent")
            return Data("{}".utf8)
        }
        switch route {
        case .trip: return try JSONSerialization.data(withJSONObject: try await tripObject(key))
        case .media: return try JSONSerialization.data(withJSONObject: try await mediaList(key))
        case .stops: return try JSONSerialization.data(withJSONObject: try await stopList(key))
        case .days: return try JSONSerialization.data(withJSONObject: try await dayList(key))
        case let .route(day):
            // The share link has one line for the whole trip, not one per day: a day asks for nothing.
            if day != nil { return Data(#"{"type":"FeatureCollection","features":[]}"#.utf8) }
            return try await call(key, "GET", "route").0
        case .notes: return try await call(key, "GET", "notes").0
        case .comments:
            let list = try array(try await call(key, "GET", "comments").0)
            return try JSONSerialization.data(withJSONObject: list.map { mapComment($0, key) })
        case .reactions: return try await reactions(key)
        case let .addMediaComment(media): return try await addComment(key, sub: "media/\(seg(media))/comments", body: body)
        case let .addDayComment(day): return try await addComment(key, sub: "days/\(seg(day))/comments", body: body)
        case let .setMediaReaction(media): return try await react(key, sub: "media/\(seg(media))/reaction", body: body)
        case let .setCommentReaction(comment): return try await react(key, sub: "comments/\(seg(comment))/reaction", body: body)
        case let .image(media, size):
            return try await call(key, "GET", "media/\(seg(media))/thumbnail", query: "size=\(size)", accept: "image/*").0
        case let .videoURL(media):
            let token = try await FollowStore.shared.token(key)
            guard let r = FollowStore.shared.record(key) else { throw refusal() }
            let url = "\(r.base)/api/share/\(r.slug)/media/\(seg(media))/video?t=\(seg(token))"
            return try JSONSerialization.data(withJSONObject: ["url": url])
        }
    }

    /// An original photo or film to a temporary file; nothing else of a followed trip is a file.
    static func file(_ path: String, retried: Bool = false, watch: DownloadWatch? = nil) async throws -> (URL, HTTPURLResponse) {
        guard let (key, route) = FollowLogic.classify(method: "GET", path: path), case let .image(media, size) = route,
              let r = FollowStore.shared.record(key) else { throw refusal() }
        let token = try await FollowStore.shared.token(key)
        guard let url = URL(string: "\(r.base)/api/share/\(r.slug)/media/\(seg(media))/thumbnail?size=\(size)") else { throw refusal() }
        var req = URLRequest(url: url, timeoutInterval: 120)
        req.setValue("*/*", forHTTPHeaderField: "Accept")
        req.setValue(token, forHTTPHeaderField: "x-share-token")
        let (temp, response): (URL, URLResponse)
        do { (temp, response) = try await URLSession.shared.download(for: req, delegate: watch) } catch { throw Api.Failure(message: "Kan de server niet bereiken") }
        guard let http = response as? HTTPURLResponse else { throw Api.Failure(message: "Onverwacht antwoord van de server") }
        if http.statusCode == 401 && !retried {
            _ = try await FollowStore.shared.renewToken(key)
            return try await file(path, retried: true, watch: watch)
        }
        guard (200..<300).contains(http.statusCode) else { throw Api.Failure(message: "De server gaf \(http.statusCode)", status: http.statusCode) }
        let kept = FileManager.default.temporaryDirectory.appendingPathComponent(UUID().uuidString)
        try FileManager.default.moveItem(at: temp, to: kept)
        return (kept, http)
    }

    // MARK: The share API

    /// One path segment, safe in a URL.
    private static func seg(_ s: String) -> String {
        s.addingPercentEncoding(withAllowedCharacters: CharacterSet(charactersIn: "abcdefghijklmnopqrstuvwxyzABCDEFGHIJKLMNOPQRSTUVWXYZ0123456789-_.~")) ?? ""
    }

    /// POST <base>/api/share/<slug>/session: a share session token, for a link with or without a password.
    static func session(base: String, slug: String, password: String?) async throws -> String {
        let (data, code) = try await plain("POST", "\(base)/api/share/\(slug)/session", body: password.map { ["password": $0] } ?? [:])
        guard (200..<300).contains(code) else { throw failure(data, code) }
        guard let token = (try? JSONSerialization.jsonObject(with: data) as? [String: Any])?["token"] as? String else {
            throw Api.Failure(message: "Onverwacht antwoord van de server")
        }
        return token
    }

    /// GET <base>/api/share/<slug>/info: the title, whether there is a password, and the server's own lasting address.
    static func info(base: String, slug: String) async throws -> (title: String, hasPassword: Bool, server: String?) {
        let (data, code) = try await plain("GET", "\(base)/api/share/\(slug)/info", body: nil)
        guard (200..<300).contains(code) else { throw failure(data, code) }
        let o = (try? JSONSerialization.jsonObject(with: data) as? [String: Any]) ?? [:]
        return (o["title"] as? String ?? "Reis", o["hasPassword"] as? Bool ?? false, o["server"] as? String)
    }

    /// A call without a session (info, session), with a clear failure.
    private static func plain(_ method: String, _ address: String, body: [String: Any]?) async throws -> (Data, Int) {
        guard let url = URL(string: address) else { throw Api.Failure(message: "Dat serveradres klopt niet") }
        var req = URLRequest(url: url, timeoutInterval: 15)
        req.httpMethod = method
        req.setValue("application/json", forHTTPHeaderField: "Accept")
        if let body {
            req.setValue("application/json", forHTTPHeaderField: "Content-Type")
            req.httpBody = try JSONSerialization.data(withJSONObject: body)
        }
        do {
            let (data, response) = try await URLSession.shared.data(for: req)
            return (data, (response as? HTTPURLResponse)?.statusCode ?? 0)
        } catch {
            let code = (error as? URLError)?.code.rawValue ?? 0
            Api.log.error("follow request failed host=\(url.host() ?? "?", privacy: .public) urlError=\(code, privacy: .public)")
            throw Api.Failure(message: "Kan de server niet bereiken")
        }
    }

    private static func failure(_ data: Data, _ code: Int) -> Api.Failure {
        let message = (try? JSONSerialization.jsonObject(with: data) as? [String: Any])?["message"] as? String
        return Api.Failure(message: message.flatMap { $0.isEmpty ? nil : $0 } ?? "De server gaf \(code)", status: code)
    }

    /// A call on the share link with its session; one retry with a new session when the token was turned down.
    private static func call(_ key: String, _ method: String, _ sub: String, query: String = "", body: [String: Any]? = nil,
                             reactor: Bool = false, accept: String = "application/json", retried: Bool = false) async throws -> (Data, Int) {
        guard let r = FollowStore.shared.record(key) else { throw Api.Failure(message: "Je volgt deze reis niet meer") }
        let token = try await FollowStore.shared.token(key)
        guard let url = URL(string: "\(r.base)/api/share/\(r.slug)/\(sub)" + (query.isEmpty ? "" : "?" + query)) else { throw refusal() }
        var req = URLRequest(url: url, timeoutInterval: 30)
        req.httpMethod = method
        req.setValue(accept, forHTTPHeaderField: "Accept")
        req.setValue(token, forHTTPHeaderField: "x-share-token")
        if reactor { req.setValue(FollowStore.shared.reactorKey, forHTTPHeaderField: "x-reactor") }
        if let body {
            req.setValue("application/json", forHTTPHeaderField: "Content-Type")
            req.httpBody = try JSONSerialization.data(withJSONObject: body)
        }
        let data: Data, response: URLResponse
        do { (data, response) = try await URLSession.shared.data(for: req) } catch {
            let code = (error as? URLError)?.code.rawValue ?? 0
            Api.log.error("follow request failed host=\(url.host() ?? "?", privacy: .public) urlError=\(code, privacy: .public)")
            throw Api.Failure(message: "Kan de server niet bereiken")
        }
        let code = (response as? HTTPURLResponse)?.statusCode ?? 0
        if code == 401 && !retried {
            _ = try await FollowStore.shared.renewToken(key)
            return try await call(key, method, sub, query: query, body: body, reactor: reactor, accept: accept, retried: true)
        }
        guard (200..<300).contains(code) else { throw failure(data, code) }
        return (data, code)
    }

    private static func object(_ data: Data) throws -> [String: Any] {
        guard let o = try JSONSerialization.jsonObject(with: data) as? [String: Any] else { throw Api.Failure(message: "Onverwacht antwoord van de server") }
        return o
    }

    private static func array(_ data: Data) throws -> [[String: Any]] {
        guard let o = try JSONSerialization.jsonObject(with: data) as? [[String: Any]] else { throw Api.Failure(message: "Onverwacht antwoord van de server") }
        return o
    }

    // MARK: Reshaping

    /// GET /trip as the share link gives it.
    static func tripMeta(_ key: String) async throws -> [String: Any] { try object(try await call(key, "GET", "trip").0) }

    /// The trip in the shape of an entry of the app's own trip list (what Remote.parseTrips reads).
    static func tripObject(_ key: String) async throws -> [String: Any] {
        let t = try await tripMeta(key)
        var o: [String: Any] = [
            "id": FollowLogic.tripId(key), "title": t["title"] as? String ?? "Reis",
            "startDate": t["startDate"] as Any, "endDate": t["endDate"] as Any,
            "members": t["members"] as? [[String: Any]] ?? [],
        ]
        if let c = t["color"] as? String { o["color"] = c }
        if let cover = t["resolvedCoverId"] as? String, !cover.isEmpty { o["resolvedCoverId"] = FollowLogic.mediaId(key, cover) }
        if let stats = t["stats"] as? [String: Any], let km = stats["distanceKm"] { o["distanceKm"] = km }
        // The owner's line, as the share link gives it.
        if let data = try? await call(key, "GET", "route").0, let route = try? object(data) {
            var lines: [[[Double]]] = []
            for f in route["features"] as? [[String: Any]] ?? [] {
                guard let g = f["geometry"] as? [String: Any] else { continue }
                if g["type"] as? String == "MultiLineString" {
                    lines += (g["coordinates"] as? [[[Double]]] ?? [])
                } else if let line = g["coordinates"] as? [[Double]] {
                    lines.append(line)
                }
            }
            o["routePath"] = lines
        }
        return o
    }

    /// What the guest home keeps of a followed trip: the owner's line thinned to about 600 points in all, the located
    /// stops and the 12 newest photos, read from /route, /stops and /media of the share link (as Android's shape).
    static func shape(_ key: String) async throws -> (route: [[[Double]]], stops: [FollowNow.Place], recent: [FollowNow.Photo]) {
        var lines: [[[Double]]] = []
        let route = try object(try await call(key, "GET", "route").0)
        for f in route["features"] as? [[String: Any]] ?? [] {
            guard let g = f["geometry"] as? [String: Any] else { continue }
            let pieces: [[[Double]]]
            switch g["type"] as? String {
            case "LineString": pieces = [g["coordinates"] as? [[Double]] ?? []]
            case "MultiLineString": pieces = g["coordinates"] as? [[[Double]]] ?? []
            default: pieces = []
            }
            for piece in pieces {
                let pts = piece.filter { $0.count >= 2 }
                if pts.count >= 2 { lines.append(pts) }
            }
        }
        // About six hundred points in all, however many pieces the line has.
        let each = max(12, 600 / max(1, lines.count))
        let thinned = lines.map { line in
            FollowNow.thin(line, max: each).map { [($0[0] * 1e5).rounded() / 1e5, ($0[1] * 1e5).rounded() / 1e5] }
        }
        var stops: [FollowNow.Place] = []
        for s in try array(try await call(key, "GET", "stops").0) {
            guard let lat = (s["latitude"] as? NSNumber)?.doubleValue, let lon = (s["longitude"] as? NSNumber)?.doubleValue else { continue }
            let parent = s["parentStopId"] as? String ?? ""
            stops.append(FollowNow.Place(
                name: s["name"] as? String ?? "", lon: lon, lat: lat,
                from: String((s["arrivalDate"] as? String ?? "").prefix(10)), to: String((s["departureDate"] as? String ?? "").prefix(10)),
                dayTrip: (s["dayTripDate"] as? String).map { String($0.prefix(10)) }.flatMap { $0.count == 10 ? $0 : nil },
                child: !parent.isEmpty
            ))
        }
        let media = try array(try await call(key, "GET", "media").0).sorted { ($0["takenAt"] as? String ?? "") > ($1["takenAt"] as? String ?? "") }
        let recent = media.prefix(12).compactMap { m -> FollowNow.Photo? in
            guard let id = m["id"] as? String else { return nil }
            return FollowNow.Photo(id: id, takenAt: m["takenAt"] as? String ?? "", lon: (m["longitude"] as? NSNumber)?.doubleValue, lat: (m["latitude"] as? NSNumber)?.doubleValue)
        }
        return (thinned, stops, recent)
    }

    private static func mediaList(_ key: String) async throws -> [[String: Any]] {
        try array(try await call(key, "GET", "media").0).compactMap { m in
            guard let id = m["id"] as? String else { return nil }
            var m = m
            m["id"] = FollowLogic.mediaId(key, id)
            // Their Immich is not yours: nothing to open there.
            m["immichAssetId"] = nil
            return m
        }
    }

    private static func stopList(_ key: String) async throws -> [[String: Any]] {
        try array(try await call(key, "GET", "stops").0).map { s in
            var s = s
            if let c = s["coverMediaId"] as? String, !c.isEmpty { s["coverMediaId"] = FollowLogic.mediaId(key, c) }
            return s
        }
    }

    /// The days that have photos, for the map's day pill (the share link has no day list of its own).
    private static func dayList(_ key: String) async throws -> [[String: Any]] {
        var counts: [String: Int] = [:]
        for m in try array(try await call(key, "GET", "media").0) {
            guard let d = PhotoDay.of(takenAt: m["takenAt"] as? String, takenAtLocal: m["takenAtLocal"] as? String) else { continue }
            counts[PlannerRemote.isoDay(d), default: 0] += 1
        }
        return counts.keys.sorted().map { ["day": $0, "points": 0, "photos": counts[$0] ?? 0] }
    }

    private static func mapComment(_ c: [String: Any], _ key: String) -> [String: Any] {
        var c = c
        if let m = c["mediaId"] as? String { c["mediaId"] = FollowLogic.mediaId(key, m) }
        // A guest takes nothing away, not even their own.
        c["canDelete"] = false
        return c
    }

    private static func reactions(_ key: String) async throws -> Data {
        var o = try object(try await call(key, "GET", "reactions", reactor: true).0)
        o["counts"] = (o["counts"] as? [[String: Any]] ?? []).map { c in
            var c = c
            if let t = c["target"] as? String { c["target"] = FollowLogic.mediaId(key, t) }
            return c
        }
        if let mine = o["mine"] as? [String: String] {
            o["mine"] = Dictionary(uniqueKeysWithValues: mine.map { (FollowLogic.mediaId(key, $0.key), $0.value) })
        }
        if let names = o["names"] as? [String: Any] {
            o["names"] = Dictionary(uniqueKeysWithValues: names.map { (FollowLogic.mediaId(key, $0.key), $0.value) })
        }
        return try JSONSerialization.data(withJSONObject: o)
    }

    private static func addComment(_ key: String, sub: String, body: [String: Any]?) async throws -> Data {
        guard let text = body?["body"] as? String, !text.isEmpty else { throw Api.Failure(message: "Schrijf eerst een reactie") }
        guard let name = FollowStore.shared.guestName else { throw Api.Failure(message: "Vul eerst je naam in") }
        let made = try object(try await call(key, "POST", sub, body: ["name": name, "body": text]).0)
        return try JSONSerialization.data(withJSONObject: mapComment(made, key))
    }

    private static func react(_ key: String, sub: String, body: [String: Any]?) async throws -> Data {
        let kind: Any = (body?["kind"] as? String) ?? NSNull()
        var payload: [String: Any] = ["kind": kind]
        // The name the guest last gave for a comment goes along with the like; left out when none is remembered.
        if let name = FollowStore.shared.guestName { payload["name"] = name }
        _ = try await call(key, "PUT", sub, body: payload, reactor: true)
        return Data("{}".utf8)
    }

    // MARK: New photos

    /// How many photos there are and when the newest was taken; an older server without /latest is counted from /media.
    static func latest(_ key: String) async throws -> (count: Int, latestTakenAt: String?) {
        do {
            let o = try object(try await call(key, "GET", "latest").0)
            return ((o["count"] as? NSNumber)?.intValue ?? 0, o["latestTakenAt"] as? String)
        } catch let failure as Api.Failure where failure.status == 404 {
            let list = try array(try await call(key, "GET", "media").0)
            return (list.count, list.compactMap { $0["takenAt"] as? String }.max())
        }
    }
}

// MARK: Looking at the follows in the background

/// The check iOS runs now and then (also with the app closed, also without an account): is there a new photo on a
/// followed trip? It tells once per batch of photos, as Android's NotifyJob.
enum FollowWatch {
    static func check(notify: Bool) async {
        let store = FollowStore.shared
        let active = store.records.filter { !$0.gone }
        guard !active.isEmpty else { return }
        let allowed = notify ? await Notices.permitted() : false
        for r in active {
            guard let latest = try? await FollowBackend.latest(r.key), let now = store.record(r.key) else { continue }
            store.update(r.key) { $0.knownCount = latest.count }
            guard allowed else { continue }
            let d = FollowLogic.notifyDecision(count: latest.count, seen: now.seenCount, notified: now.notifiedCount)
            if let n = d.notify { post(now, FollowLogic.notificationText(n)) }
            store.update(r.key) { $0.notifiedCount = d.notified }
        }
    }

    private static func post(_ r: FollowRecord, _ text: String) {
        let content = UNMutableNotificationContent()
        content.title = r.title
        content.body = text
        content.sound = .default
        content.userInfo = [Notices.followKey: r.id]
        UNUserNotificationCenter.current().add(UNNotificationRequest(identifier: "follow-" + r.key, content: content, trigger: nil))
    }
}

/// Tapping a notification of a followed trip opens the app on it.
final class FollowNotificationDelegate: NSObject, UNUserNotificationCenterDelegate {
    static let shared = FollowNotificationDelegate()

    nonisolated func userNotificationCenter(_ center: UNUserNotificationCenter, didReceive response: UNNotificationResponse) async {
        guard let id = response.notification.request.content.userInfo[Notices.followKey] as? String else { return }
        await MainActor.run { FollowStore.shared.openRequest = id }
    }
}

// MARK: The way in

/// The stroom of spec 4: a link (pasted, or opened from outside) becomes a follow and the trip opens.
@Observable
final class FollowFlow {
    static let shared = FollowFlow()

    enum Step: Equatable {
        case link
        case working
        case password(title: String)
    }

    var presented = false
    var step: Step = .link
    var field = ""
    var password = ""
    var error: String?
    /// After the first follow of this phone, and only before iOS has asked: what a notification is for.
    var askNotify = false
    private var pending: FollowLogic.Link?

    private init() {}

    /// The sheet to paste a link, with the clipboard's link already in when it holds one.
    func present() {
        step = .link
        error = nil
        password = ""
        field = ""
        pending = nil
        presented = true
        let board = UIPasteboard.general
        // Only when the clipboard looks like a link is it read, so the system's paste notice stays away otherwise.
        Task {
            guard let found = try? await board.detectedPatterns(for: [\.probableWebURL]), found.contains(\.probableWebURL) else { return }
            if presented, step == .link, field.isEmpty, let text = board.string, FollowLogic.parseLink(text) != nil { field = text }
        }
    }

    // MARK: The clipboard

    /// "Link gekopieerd?": offered when a new link is on the clipboard.
    var clipOffer = false
    private var clipChecked = false
    private static let clipKey = "follow.clipHandled"

    /// Looks at the clipboard without reading it (no paste notice): has it a link, and is it a new one?
    func checkClipboard() async {
        let board = UIPasteboard.general
        clipChecked = true
        guard !presented, !clipOffer else { return }
        let count = board.changeCount
        let handled = UserDefaults.standard.object(forKey: Self.clipKey) as? Int
        guard FollowLogic.offerClipboard(hasLink: true, changeCount: count, lastHandled: handled) else { return }
        let found = (try? await board.detectedPatterns(for: [\.probableWebURL])) ?? []
        guard board.hasURLs || found.contains(\.probableWebURL), !presented else { return }
        clipOffer = true
    }

    /// The app goes to the background: what is on the clipboard by now was seen or copied in the app itself (your own
    /// share link), so only something copied elsewhere after this is offered.
    func leftApp() {
        guard clipChecked, !clipOffer else { return }
        markClipboard()
    }

    private func markClipboard() {
        UserDefaults.standard.set(UIPasteboard.general.changeCount, forKey: Self.clipKey)
    }

    /// "Niet nu": this clipboard is not asked about again.
    func dismissClipboard() {
        markClipboard()
        clipOffer = false
    }

    /// What the system's paste button handed over: followed like a pasted link, or "Dit is geen link van een reis".
    func pasted(_ providers: [NSItemProvider]) {
        Task {
            var text: String?
            for p in providers {
                if p.canLoadObject(ofClass: URL.self), let url = await Self.loadURL(p) { text = url.absoluteString; break }
                if p.canLoadObject(ofClass: String.self), let s = await Self.loadString(p) { text = s; break }
            }
            markClipboard()
            clipOffer = false
            // After the small sheet has gone, so the next one can come up.
            try? await Task.sleep(for: .milliseconds(450))
            step = .working
            error = nil
            password = ""
            field = text ?? ""
            pending = nil
            presented = true
            submitLink()
        }
    }

    /// The paste button in the sheet: the clipboard's text into the field, and on at once when it is a trip link.
    func pastedHere(_ providers: [NSItemProvider]) {
        Task {
            var text: String?
            for p in providers {
                if p.canLoadObject(ofClass: URL.self), let url = await Self.loadURL(p) { text = url.absoluteString; break }
                if p.canLoadObject(ofClass: String.self), let s = await Self.loadString(p) { text = s; break }
            }
            guard let text, step == .link else { return }
            field = text
            if FollowLogic.parseLink(text) != nil { submitLink() }
        }
    }

    nonisolated private static func loadURL(_ p: NSItemProvider) async -> URL? {
        await withCheckedContinuation { (c: CheckedContinuation<URL?, Never>) in
            _ = p.loadObject(ofClass: URL.self) { object, _ in c.resume(returning: object) }
        }
    }

    nonisolated private static func loadString(_ p: NSItemProvider) async -> String? {
        await withCheckedContinuation { (c: CheckedContinuation<String?, Never>) in
            _ = p.loadObject(ofClass: String.self) { object, _ in c.resume(returning: object) }
        }
    }

    /// A link that came in from outside (markmysteps://follow?link=..., a Universal Link): followed at once.
    func handleIncoming(_ url: URL) {
        step = .working
        error = nil
        password = ""
        field = url.absoluteString
        pending = nil
        presented = true
        submitLink()
    }

    func submitLink() {
        guard let link = FollowLogic.parseLink(field) else {
            step = .link
            error = "Dit is geen link van een reis"
            return
        }
        pending = link
        run(link, password: nil)
    }

    func submitPassword() {
        guard let link = pending, !password.isEmpty else { return }
        run(link, password: password)
    }

    private func run(_ link: FollowLogic.Link, password: String?) {
        step = .working
        error = nil
        Task {
            let result = await Self.follow(link, password: password)
            switch result {
            case let .opened(id, first):
                presented = false
                FollowStore.shared.openRequest = id
                if first { askNotifyOnce() }
            case let .needsPassword(title):
                step = .password(title: title)
            case let .failed(message, wrongPassword):
                step = wrongPassword ? .password(title: lastTitle ?? "") : .link
                error = message
            }
        }
    }

    /// The trip's title from the link's info, for the password step.
    private var lastTitle: String?

    private func askNotifyOnce() {
        guard !UserDefaults.standard.bool(forKey: "follow.notifyAsked") else { return }
        UserDefaults.standard.set(true, forKey: "follow.notifyAsked")
        Task {
            // Once iOS has its answer there is nothing left to ask.
            guard await Notices.undecided() else { return Notices.schedule() }
            // After the trip has opened, so the question lands on it.
            try? await Task.sleep(for: .milliseconds(900))
            askNotify = true
        }
    }

    func allowNotify() {
        askNotify = false
        Task {
            _ = await Notices.requestPermission()
            Notices.schedule()
        }
    }

    enum Result {
        case opened(id: String, first: Bool)
        case needsPassword(title: String)
        case failed(String, wrongPassword: Bool)
    }

    /// The flow itself: already followed, or one of your own trips, or the link's info, its password, a session and the
    /// trip; then the follow is kept.
    static func follow(_ link: FollowLogic.Link, password: String?) async -> Result {
        let store = FollowStore.shared
        let linkKey = FollowLogic.key(base: link.base, slug: link.slug)
        if let r = store.record(linkKey), !r.gone { return .opened(id: r.id, first: false) }
        let info: (title: String, hasPassword: Bool, server: String?)
        do { info = try await FollowBackend.info(base: link.base, slug: link.slug) } catch let f as Api.Failure {
            return .failed(f.status == 404 ? "Deze link werkt niet meer" : f.message, wrongPassword: false)
        } catch { return .failed("Kan de server niet bereiken", wrongPassword: false) }
        // Kept on the server's own lasting address, not the link's: following goes on if that domain ever goes (Mark).
        // The same trip through another address of its server is the same follow.
        let home = FollowLogic.home(link, server: info.server)
        let key = FollowLogic.key(base: home.base, slug: home.slug)
        if key != linkKey, let r = store.record(key), !r.gone { return .opened(id: r.id, first: false) }
        FollowFlow.shared.lastTitle = info.title
        // A link of your own trip, on your own server: that trip opens, nothing is followed.
        if Api.shared.signedIn, link.base == Api.shared.base || home.base == Api.shared.base, let own = Store.shared.trips.first(where: { $0.title == info.title }) {
            return .opened(id: own.id, first: false)
        }
        if info.hasPassword && password == nil { return .needsPassword(title: info.title) }
        let token: String
        do { token = try await FollowBackend.session(base: home.base, slug: home.slug, password: info.hasPassword ? password : nil) } catch let f as Api.Failure {
            if f.status == 401 || f.status == 403 { return .failed("Verkeerd wachtwoord", wrongPassword: true) }
            return .failed(f.status == 404 ? "Deze link werkt niet meer" : f.message, wrongPassword: false)
        } catch { return .failed("Kan de server niet bereiken", wrongPassword: false) }
        let had = store.record(key)
        let first = store.records.isEmpty
        var record = FollowRecord(
            key: key, base: home.base, slug: home.slug, url: FollowLogic.shareURL(base: home.base, slug: home.slug), token: token, tokenAt: Date(),
            hasPassword: info.hasPassword, title: info.title, coverId: nil, startDate: nil, endDate: nil, color: nil, addedAt: had?.addedAt ?? Date(),
            seenCount: had?.seenCount ?? 0, seenTakenAt: had?.seenTakenAt, notifiedCount: had?.notifiedCount ?? 0, knownCount: had?.knownCount, gone: false
        )
        if info.hasPassword, let password { Keychain.set(FollowStore.passwordAccount(key), password) }
        store.add(record)
        // A trip followed just now has nothing new: what is on it already counts as seen and told about.
        let already: (count: Int, latestTakenAt: String?)? = had == nil ? try? await FollowBackend.latest(key) : nil
        do {
            let t = try await FollowBackend.tripMeta(key)
            record.title = (t["title"] as? String).flatMap { $0.isEmpty ? nil : $0 } ?? record.title
            record.coverId = (t["resolvedCoverId"] as? String).flatMap { $0.isEmpty ? nil : $0 }
            record.startDate = (t["startDate"] as? String).map { String($0.prefix(10)) }
            record.endDate = (t["endDate"] as? String).map { String($0.prefix(10)) }
            record.color = t["color"] as? String
            if let already {
                record.seenCount = already.count
                record.notifiedCount = already.count
                record.knownCount = already.count
                record.seenTakenAt = already.latestTakenAt
            }
            store.add(record)
        } catch let f as Api.Failure {
            if had == nil { store.remove(key) }
            return .failed(f.status == 404 ? "Deze link werkt niet meer" : f.message, wrongPassword: false)
        } catch {
            if had == nil { store.remove(key) }
            return .failed("Kan de server niet bereiken", wrongPassword: false)
        }
        await store.refresh(key)
        // The first follow of this phone also starts the quiet check for new photos.
        Notices.schedule()
        return .opened(id: record.id, first: first)
    }
}
