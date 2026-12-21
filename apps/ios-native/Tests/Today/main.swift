import Foundation

var failed = 0
func check(_ what: String, _ ok: Bool) { if !ok { failed += 1; print("FAIL \(what)") } }
let iso = ISO8601DateFormatter()
func day(_ now: String, _ zone: String) -> String { String(iso.string(from: Today.at(iso.date(from: now)!, in: TimeZone(identifier: zone)!)).prefix(20)) }

check("just after midnight in Yerevan", day("2026-12-20T20:30:00Z", "Asia/Yerevan") == "2026-12-21T00:00:00Z")
check("the evening in New York", day("2026-12-22T01:00:00Z", "America/New_York") == "2026-12-21T00:00:00Z")
check("in the middle of the day", day("2026-12-21T12:00:00Z", "Europe/Amsterdam") == "2026-12-21T00:00:00Z")
check("the far side of the date line", day("2026-12-20T10:30:00Z", "Pacific/Kiritimati") == "2026-12-21T00:00:00Z")
check("over the new year", day("2026-12-31T23:30:00Z", "Europe/Amsterdam") == "2027-01-01T00:00:00Z")

print(failed == 0 ? "today: all good" : "today: \(failed) failed")
exit(failed == 0 ? 0 : 1)
