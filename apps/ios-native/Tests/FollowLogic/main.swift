import Foundation

// Checks the pure rules of MarkMySteps/FollowLogic.swift (follow key, ids, links, routes, notifications) without the
// app or a simulator. Run: Tests/run-follow-logic.sh

var failures = 0
var passed = 0
func check(_ name: String, _ got: some Equatable, _ want: some Equatable) {
    if "\(got)" == "\(want)" { passed += 1 } else { failures += 1; print("FAIL \(name): got \(got), want \(want)") }
}

// The key: first 12 hex characters of SHA-256("<base>|<slug>"). Reference value from `printf` and shasum.
check("key of a known pair", FollowLogic.key(base: "http://localhost:3000", slug: "demo"), "88c847a040e5")
check("key is 12 hex", FollowLogic.key(base: "https://a.nl", slug: "x").count, 12)
check("key depends on the base", FollowLogic.key(base: "https://a.nl", slug: "x") != FollowLogic.key(base: "https://b.nl", slug: "x"), true)

// Ids both ways.
let k = "0123456789ab"
check("trip id", FollowLogic.tripId(k), "follow~0123456789ab")
check("media id", FollowLogic.mediaId(k, "p-1"), "follow~0123456789ab~p-1")
check("parse trip id", FollowLogic.parseId("follow~0123456789ab")?.key, Optional(k))
check("trip id has no media", FollowLogic.parseId("follow~0123456789ab")?.media, String?.none)
check("parse media id", FollowLogic.parseId("follow~0123456789ab~p-1")?.media, Optional("p-1"))
check("a media id may hold a tilde", FollowLogic.parseId("follow~0123456789ab~a~b")?.media, Optional("a~b"))
check("short key is no id", FollowLogic.parseId("follow~0123") == nil, true)
check("uuid is no follow id", FollowLogic.parseId("6f1c2c3e-0000-4000-8000-000000000000") == nil, true)
check("empty media after tilde is no id", FollowLogic.parseId("follow~0123456789ab~") == nil, true)
check("round trip", FollowLogic.parseId(FollowLogic.mediaId(k, "x"))?.media, Optional("x"))
check("concerns a path", FollowLogic.concerns("/api/media/follow~0123456789ab~p/thumbnail?size=preview"), true)
check("own path is not followed", FollowLogic.concerns("/api/trips/6f1c2c3e/media"), false)

// Links.
func link(_ s: String) -> String { FollowLogic.parseLink(s).map { "\($0.base)|\($0.slug)" } ?? "nil" }
check("plain link", link("https://reizen.example.nl/s/abc123"), "https://reizen.example.nl|abc123")
check("with port and http on localhost", link("http://localhost:3000/s/demo"), "http://localhost:3000|demo")
check("android emulator host", link("http://10.0.2.2:3000/s/demo"), "http://10.0.2.2:3000|demo")
check("http elsewhere becomes https", link("http://reizen.example.nl/s/abc"), "https://reizen.example.nl|abc")
check("default port dropped", link("https://reizen.example.nl:443/s/abc"), "https://reizen.example.nl|abc")
check("host in lower case", link("https://Reizen.Example.NL/s/AbC"), "https://reizen.example.nl|AbC")
check("trailing slash", link("https://x.nl/s/abc/"), "https://x.nl|abc")
check("query and fragment", link("https://x.nl/s/abc?utm=1#top"), "https://x.nl|abc")
check("words around it", link("Kijk mee met onze reis: https://x.nl/s/abc, leuk hè"), "https://x.nl|abc")
check("sentence end", link("Onze reis staat op https://x.nl/s/abc."), "https://x.nl|abc")
check("in brackets", link("(https://x.nl/s/abc)"), "https://x.nl|abc")
check("two links, the first trip link", link("https://x.nl/about en https://y.nl/s/zzz"), "https://y.nl|zzz")
check("without a scheme", link("reizen.example.nl/s/abc"), "https://reizen.example.nl|abc")
check("custom scheme", link("markmysteps://follow?link=https%3A%2F%2Fx.nl%2Fs%2Fabc"), "https://x.nl|abc")
check("custom scheme with a local link", link("markmysteps://follow?link=http%3A%2F%2Flocalhost%3A3000%2Fs%2Fdemo"), "http://localhost:3000|demo")
check("custom scheme, wrong host", link("markmysteps://other?link=https%3A%2F%2Fx.nl%2Fs%2Fabc"), "nil")
check("custom scheme without link", link("markmysteps://follow"), "nil")
check("custom scheme inside custom scheme", link("markmysteps://follow?link=markmysteps%3A%2F%2Ffollow"), "nil")
check("a trip page of the app is no share link", link("https://x.nl/trips/6f1c2c3e-0000-4000-8000-000000000000"), "nil")
check("another site", link("https://example.com/"), "nil")
check("share path with more", link("https://x.nl/s/abc/extra"), "nil")
check("empty slug", link("https://x.nl/s/"), "nil")
check("slug with odd characters", link("https://x.nl/s/a%20b"), "nil")
check("no link at all", link("zomaar wat tekst"), "nil")
check("empty", link(""), "nil")
check("ftp", link("ftp://x.nl/s/abc"), "nil")
check("local hosts", [FollowLogic.isLocalHost("localhost"), FollowLogic.isLocalHost("192.168.1.20"), FollowLogic.isLocalHost("172.20.0.1"), FollowLogic.isLocalHost("10.0.2.2")], [true, true, true, true])
check("public hosts", [FollowLogic.isLocalHost("example.com"), FollowLogic.isLocalHost("8.8.8.8"), FollowLogic.isLocalHost("172.32.0.1"), FollowLogic.isLocalHost("11.0.0.1")], [false, false, false, false])

// Requests: what is known, and what is not (that one fails closed).
func route(_ m: String, _ p: String) -> String { FollowLogic.classify(method: m, path: p).map { "\($0.key):\($0.route)" } ?? "nil" }
let t = "/api/trips/follow~0123456789ab"
check("trip", route("GET", t), "\(k):trip")
check("media", route("GET", t + "/media"), "\(k):media")
check("stops", route("GET", t + "/stops"), "\(k):stops")
check("route", route("GET", t + "/route"), "\(k):route(day: nil)")
check("route of a day", route("GET", t + "/route?day=2026-05-04"), "\(k):route(day: Optional(\"2026-05-04\"))")
check("days", route("GET", t + "/days"), "\(k):days")
check("notes", route("GET", t + "/notes"), "\(k):notes")
check("comments", route("GET", t + "/comments"), "\(k):comments")
check("reactions", route("GET", t + "/reactions"), "\(k):reactions")
check("comment on a photo", route("POST", t + "/media/follow~0123456789ab~p1/comments"), "\(k):addMediaComment(media: \"p1\")")
check("comment on a day", route("POST", t + "/days/2026-05-04/comments"), "\(k):addDayComment(day: \"2026-05-04\")")
check("like a photo", route("PUT", t + "/media/follow~0123456789ab~p1/reaction"), "\(k):setMediaReaction(media: \"p1\")")
check("like a comment", route("PUT", t + "/comments/c9/reaction"), "\(k):setCommentReaction(comment: \"c9\")")
check("thumbnail", route("GET", "/api/media/follow~0123456789ab~p1/thumbnail?size=preview"), "\(k):image(media: \"p1\", size: \"preview\")")
check("thumbnail default size", route("GET", "/api/media/follow~0123456789ab~p1/thumbnail"), "\(k):image(media: \"p1\", size: \"thumbnail\")")
check("odd size is not known", route("GET", "/api/media/follow~0123456789ab~p1/thumbnail?size=huge"), "nil")
check("original", route("GET", "/api/media/follow~0123456789ab~p1/thumbnail?size=original"), "\(k):image(media: \"p1\", size: \"original\")")
check("video address", route("GET", "/api/media/follow~0123456789ab~p1/video-url"), "\(k):videoURL(media: \"p1\")")
check("a photo of another follow in a comment path", route("POST", t + "/media/follow~ffffffffffff~p1/comments"), "nil")
// Everything else on a followed trip is refused.
check("rename", route("PATCH", t), "nil")
check("delete", route("DELETE", t), "nil")
check("share links", route("GET", t + "/share"), "nil")
check("members", route("POST", t + "/members"), "nil")
check("stop edit", route("PATCH", t + "/stops/s1"), "nil")
check("stops order", route("PUT", t + "/stops/order"), "nil")
check("track points", route("POST", t + "/points/batch"), "nil")
check("sync", route("POST", t + "/sync"), "nil")
check("notes write", route("PUT", t + "/notes"), "nil")
check("comment delete", route("DELETE", t + "/comments/c1"), "nil")
check("export", route("GET", t + "/export/gpx"), "nil")
check("a write on media", route("POST", "/api/media/follow~0123456789ab~p1/thumbnail"), "nil")
check("an own trip is not routed", route("GET", "/api/trips/6f1c2c3e/media"), "nil")
check("a bad key", route("GET", "/api/trips/follow~zz/media"), "nil")

// Notifications.
func decide(_ c: Int, _ s: Int, _ n: Int) -> String { let d = FollowLogic.notifyDecision(count: c, seen: s, notified: n); return "\(d.notify.map(String.init) ?? "-"),\(d.notified)" }
check("new photos tell", decide(12, 10, 10), "2,12")
check("seen more than notified", decide(12, 10, 5), "2,12")
check("notified more than seen", decide(12, 5, 10), "2,12")
check("nothing new", decide(10, 10, 10), "-,10")
check("seen all", decide(10, 10, 4), "-,4")
check("already told", decide(12, 5, 12), "-,12")
check("photos removed lowers the notified count", decide(8, 5, 12), "-,8")
check("fell below seen", decide(4, 10, 12), "-,4")
check("first photo", decide(1, 0, 0), "1,1")
check("text one", FollowLogic.notificationText(1), "1 nieuwe foto")
check("text more", FollowLogic.notificationText(7), "7 nieuwe foto's")
check("badge", FollowLogic.newCount(count: 15, seen: 10), 5)
check("badge never negative", FollowLogic.newCount(count: 3, seen: 10), 0)
check("badge unknown count", FollowLogic.newCount(count: nil, seen: 10), 0)

// Clipboard offer.
check("new link on the clipboard", FollowLogic.offerClipboard(hasLink: true, changeCount: 5, lastHandled: 4), true)
check("first ever", FollowLogic.offerClipboard(hasLink: true, changeCount: 5, lastHandled: nil), true)
check("same clipboard again", FollowLogic.offerClipboard(hasLink: true, changeCount: 5, lastHandled: 5), false)
check("no link", FollowLogic.offerClipboard(hasLink: false, changeCount: 6, lastHandled: 5), false)

// FollowNow: the place and the day, as FollowTest.kt placeIsTodaysDayTripThenTheBedThenTheLastReached and dayCountsOnlyWhileTheTripIsOn.
let nowTrip = [
    FollowNow.Place(name: "Heenvlucht", lon: 4.76, lat: 52.31, from: "2026-12-01", to: "2026-12-01", dayTrip: nil, child: false),
    FollowNow.Place(name: "Rabat", lon: -6.84, lat: 34.02, from: "2026-12-01", to: "2026-12-03", dayTrip: nil, child: false),
    FollowNow.Place(name: "Marrakesh", lon: -7.99, lat: 31.63, from: "2026-12-03", to: "2026-12-06", dayTrip: nil, child: false),
    FollowNow.Place(name: "Imi n'Ifri", lon: -6.97, lat: 31.72, from: "2026-12-05", to: "2026-12-05", dayTrip: "2026-12-05", child: true),
    FollowNow.Place(name: "Fes", lon: -5.0, lat: 34.03, from: "2026-12-07", to: "2026-12-09", dayTrip: nil, child: false),
]
func dd(_ d: Int) -> String { String(format: "2026-12-%02d", d) }
check("place: today's day trip", FollowNow.place(nowTrip, today: dd(5))?.name ?? "-", "Imi n'Ifri")
check("place: the bed", FollowNow.place(nowTrip, today: dd(4))?.name ?? "-", "Marrakesh")
check("place: the day they move on", FollowNow.place(nowTrip, today: dd(3))?.name ?? "-", "Marrakesh")
check("place: between two stops", FollowNow.place(nowTrip, today: dd(6))?.name ?? "-", "Marrakesh")
check("place: after the last departure", FollowNow.place(nowTrip, today: dd(12))?.name ?? "-", "Fes")
check("place: the flight out is a leg", FollowNow.place(nowTrip, today: dd(1))?.name ?? "-", "Rabat")
check("place: before the trip", FollowNow.place(nowTrip, today: "2026-11-30")?.name ?? "-", "-")
func dayText(_ s: Int, _ e: Int, _ t: Int) -> String { FollowNow.day(start: dd(s), end: dd(e), today: dd(t)).map { "\($0.day) of \($0.of)" } ?? "nil" }
check("day: in the middle", dayText(1, 19, 10), "10 of 19")
check("day: the first", dayText(1, 19, 1), "1 of 19")
check("day: the last", dayText(1, 19, 19), "19 of 19")
check("day: after", dayText(1, 19, 20), "nil")
check("day: before", dayText(2, 19, 1), "nil")
check("day: across a month end", FollowNow.day(start: "2026-11-29", end: "2026-12-02", today: "2026-12-01").map { "\($0.day) of \($0.of)" } ?? "nil", "3 of 4")
check("day: nonsense", FollowNow.day(start: "", end: "x", today: dd(1)) == nil, true)
check("legs", FollowNow.isLeg("Terugvlucht") && !FollowNow.isLeg("Rabat"), true)
let longLine = (0..<1000).map { Double($0) }
let thinned = FollowNow.thin(longLine, max: 50)
check("thin keeps the count and both ends", "\(thinned.count) \(thinned.first!) \(thinned.last!)", "50 0.0 999.0")
check("thin leaves a short line", FollowNow.thin(Array(longLine.prefix(10)), max: 50).count, 10)

print("\(passed) passed, \(failures) failed")
exit(failures == 0 ? 0 : 1)
