import Foundation

var failed = 0
func check(_ what: String, _ ok: Bool) { if !ok { failed += 1; print("FAIL \(what)") } }
func token(_ payload: String) -> String {
    let b = Data(payload.utf8).base64EncodedString().replacingOccurrences(of: "+", with: "-").replacingOccurrences(of: "/", with: "_").replacingOccurrences(of: "=", with: "")
    return "x.\(b).y"
}

check("server and account", SessionOwner.of(base: "https://example.org/", token: token(#"{"sub":"u-1","email":"a@b.c"}"#)) == "https://example.org|u-1")
check("a number as account", SessionOwner.of(base: "https://example.org", token: token(#"{"sub":42}"#)) == "https://example.org|42")
check("no token", SessionOwner.of(base: "https://example.org", token: nil) == nil)
check("no token at all", SessionOwner.of(base: "https://example.org", token: "not-a-token") == nil)
check("no account in it", SessionOwner.of(base: "https://example.org", token: token(#"{"email":"a@b.c"}"#)) == nil)
check("same account keeps", SessionOwner.keeps(held: "https://example.org|u-1", now: "https://example.org|u-1"))
check("other account drops", !SessionOwner.keeps(held: "https://example.org|u-1", now: "https://example.org|u-2"))
check("other server drops", !SessionOwner.keeps(held: "https://example.org|u-1", now: "https://other.org|u-1"))
check("unknown drops", !SessionOwner.keeps(held: "?", now: "https://example.org|u-1"))
check("nothing held", !SessionOwner.keeps(held: nil, now: "https://example.org|u-1"))

print(failed == 0 ? "session owner: all good" : "session owner: \(failed) failed")
exit(failed == 0 ? 0 : 1)
