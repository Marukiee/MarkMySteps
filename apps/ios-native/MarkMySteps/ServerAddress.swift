import Foundation

/// The server a person types on the sign-in page, as an address. The same rules as SessionRules.serverBase and
/// otherBase on Android.
enum ServerAddress {
    /// The server the sign-in page starts with when nobody signed in here yet, so most people only type their name
    /// and password (BuildConfig.DEFAULT_SERVER on Android). Never in the repo: Resources/default-server.txt is
    /// git-ignored and written by whoever builds the app (the TestFlight workflow from a secret). Without it, empty.
    static let standard: String = {
        guard let url = Bundle.main.url(forResource: "default-server", withExtension: "txt"),
              let text = try? String(contentsOf: url, encoding: .utf8) else { return "" }
        return text.trimmingCharacters(in: .whitespacesAndNewlines)
    }()

    /// https unless a scheme was typed: "httpserver.nl" starts with "http" but has no scheme.
    static func base(_ typed: String) -> String {
        var b = typed.trimmingCharacters(in: .whitespacesAndNewlines)
        while b.hasSuffix("/") { b.removeLast() }
        if !b.hasPrefix("https://") && !b.hasPrefix("http://") { b = "https://" + b }
        return b
    }

    /// The same server name with "www." put in front or taken off, for a sign-in whose typed address cannot be
    /// reached or has no MarkMySteps on it. Nil for a number address, localhost or a name without a dot.
    static func other(_ base: String) -> String? {
        guard let split = base.range(of: "://") else { return nil }
        let scheme = base[..<split.lowerBound]
        let rest = base[split.upperBound...]
        if rest.hasPrefix("[") { return nil }
        let host = rest.prefix { $0 != "/" && $0 != ":" }
        if !host.contains(".") || host.allSatisfy({ $0.isNumber || $0 == "." }) { return nil }
        let other = host.lowercased().hasPrefix("www.") ? String(host.dropFirst(4)) : "www." + host
        if !other.contains(".") { return nil }
        return "\(scheme)://\(other)\(rest.dropFirst(host.count))"
    }
}
