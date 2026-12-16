import Foundation

/// How long a name may be when you type it, the same on Android, the iPhone and the web, so the cards and buttons it
/// stands on keep their shape (Mark). The server takes longer ones: a name from before stays as it is.
enum NameLimit {
    static let trip = 40
    static let username = 20
    static let person = 30
    static let guest = 30
    /// How much of a trip's name its small card on the globe shows: "ZomerZwedenVakantie 2026" and a few more (Mark: the
    /// cards were far too wide). A longer name ends in dots there.
    static let globe = 27

    /// A name of at most `max` characters as you see them; a longer one ends in dots.
    static func short(_ name: String, max: Int) -> String {
        if name.count <= max { return name }
        var cut = name.prefix(max - 1)
        while cut.last?.isWhitespace == true { cut.removeLast() }
        return cut + "…"
    }

    /// The text after an edit, kept within `max` characters as you see them (an emoji is one, and never cut in half).
    /// What was put in is cut, not what already stood around it. From a longer name from before you can only take away,
    /// or put something else in its place that does fit.
    static func fit(_ new: String, after old: String, max: Int) -> String {
        if new.count <= max { return new }
        let a = Array(old), b = Array(new)
        var head = 0
        while head < min(a.count, b.count), a[head] == b[head] { head += 1 }
        var tail = 0
        while tail < min(a.count, b.count) - head, a[a.count - 1 - tail] == b[b.count - 1 - tail] { tail += 1 }
        let put = b[head..<(b.count - tail)]
        if put.isEmpty { return new }
        let room = max - head - tail
        if room <= 0 { return old }
        // Joined to its neighbours the cut piece can count for more or less than it did alone.
        return String((String(b[..<head]) + String(put.prefix(room)) + String(b[(b.count - tail)...])).prefix(max))
    }
}
