import Foundation

/// What the server last said about a trip you opened: its photos, its stops and its day stories, kept on the phone as
/// Android's TripKeep. The pictures themselves were already kept (PhotoDisk), but not which of them belong to the trip,
/// so without a good connection a trip you had opened ten times had no photos (Mark). Now it opens on what it showed
/// last time, and the server's answer takes its place once it is there.
enum TripKeep {
    enum Part: String, CaseIterable { case media, stops, notes }

    nonisolated(unsafe) static var home = FileManager.default.urls(for: .cachesDirectory, in: .userDomainMask)[0].appendingPathComponent("trips", isDirectory: true)

    /// Counts up each time something is thrown away: an answer asked for before that is not kept any more.
    private(set) static var turn = 0

    /// A followed trip has a folder of its own, outside what signing out empties: it is no part of the account.
    private static func folder(_ tripId: String) -> URL {
        if let key = FollowLogic.parseId(tripId)?.key { return home.appendingPathComponent("follow/\(key)", isDirectory: true) }
        return home.appendingPathComponent("own/\(safe(tripId))", isDirectory: true)
    }

    /// The server makes up the id; as the name of a folder it can only be letters, digits and a hyphen.
    private static func safe(_ id: String) -> String {
        let name = id.filter { $0.isASCII && ($0.isLetter || $0.isNumber || $0 == "-") }
        return name.isEmpty ? "none" : name
    }

    private static func file(_ tripId: String, _ part: Part) -> URL { folder(tripId).appendingPathComponent(part.rawValue + ".json") }

    /// Keeps an answer that could be read. `asked` is the `turn` from before it was asked for.
    static func put(_ tripId: String, _ part: Part, _ data: Data, asked: Int) {
        guard asked == turn else { return }
        try? FileManager.default.createDirectory(at: folder(tripId), withIntermediateDirectories: true)
        try? data.write(to: file(tripId, part), options: [.atomic, .completeFileProtectionUntilFirstUserAuthentication])
    }

    static func get(_ tripId: String, _ part: Part) -> Data? { try? Data(contentsOf: file(tripId, part)) }

    static func drop(_ tripId: String, _ part: Part) {
        turn += 1
        try? FileManager.default.removeItem(at: file(tripId, part))
    }

    /// The story you just wrote with a photo, in the kept list too, so it still stands there after a restart without a connection.
    static func story(_ tripId: String, mediaId: String, text: String?) {
        guard let data = get(tripId, .media), var list = (try? JSONSerialization.jsonObject(with: data)) as? [[String: Any]] else { return }
        for i in list.indices where list[i]["id"] as? String == mediaId { list[i]["caption"] = text ?? NSNull() }
        if let new = try? JSONSerialization.data(withJSONObject: list) { put(tripId, .media, new, asked: turn) }
    }

    /// A link that has ended or does not let you in any more: nothing of it stays.
    static func forget(_ tripId: String) {
        turn += 1
        try? FileManager.default.removeItem(at: folder(tripId))
    }

    /// Your own trips are only those on the list the server just gave; what was kept of another one goes.
    static func only(_ tripIds: [String]) {
        let keep = Set(tripIds.map(safe))
        let own = home.appendingPathComponent("own", isDirectory: true)
        for url in (try? FileManager.default.contentsOfDirectory(at: own, includingPropertiesForKeys: nil)) ?? [] where !keep.contains(url.lastPathComponent) {
            try? FileManager.default.removeItem(at: url)
        }
    }

    /// Signing out: everything of the account goes, the trips you follow by a link stay.
    static func clear() {
        turn += 1
        try? FileManager.default.removeItem(at: home.appendingPathComponent("own", isDirectory: true))
    }
}
