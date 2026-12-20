import Foundation

/// Whose the route points are that wait when the server ends a session: the server and the account id in the token,
/// "https://example.org|id". Signing in again to that account sends them; another account makes them go first
/// (Api.tokens, Store.sessionOver). As on Android (SessionRules.owner).
enum SessionOwner {
    static func of(base: String, token: String?) -> String? {
        guard let part = token?.split(separator: ".").dropFirst().first, !part.isEmpty else { return nil }
        var b64 = part.replacingOccurrences(of: "-", with: "+").replacingOccurrences(of: "_", with: "/")
        while b64.count % 4 != 0 { b64 += "=" }
        guard let data = Data(base64Encoded: b64), let o = try? JSONSerialization.jsonObject(with: data) as? [String: Any] else { return nil }
        let sub: String
        if let s = o["sub"] as? String, !s.isEmpty { sub = s } else if let n = o["sub"] as? NSNumber { sub = n.stringValue } else { return nil }
        var b = base
        while b.hasSuffix("/") { b.removeLast() }
        return b + "|" + sub
    }

    /// Whether what waited from an ended session may go out with the account signed in now.
    static func keeps(held: String?, now: String?) -> Bool { held != nil && now != nil && held == now }
}
