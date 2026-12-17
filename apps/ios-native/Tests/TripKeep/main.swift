import Foundation

// What the phone keeps of a trip (TripKeep.swift), in a folder of its own for this run.
var failures = 0
func check(_ ok: Bool, _ what: String) { print(ok ? "ok   " : "FAIL ", what); if !ok { failures += 1 } }

let home = FileManager.default.temporaryDirectory.appendingPathComponent("trip-keep-\(UUID().uuidString)", isDirectory: true)
TripKeep.home = home
let mine = "0b9f3c1e-1111-4222-8333-444455556666", other = "7c2d4e5f-1111-4222-8333-444455556666"
let followed = FollowLogic.tripId("0123456789ab")
func keep(_ id: String, _ text: String = "[]") { TripKeep.put(id, .media, Data(text.utf8), asked: TripKeep.turn) }
func kept(_ id: String) -> String? { TripKeep.get(id, .media).map { String(decoding: $0, as: UTF8.self) } }

check(kept(mine) == nil, "nothing before it was read")
keep(mine, "[1]")
check(kept(mine) == "[1]" && TripKeep.get(mine, .stops) == nil && kept(other) == nil, "what the server said comes back, for that trip and part only")

keep(followed)
TripKeep.clear()
check(kept(mine) == nil && kept(followed) != nil, "signing out takes your trips and leaves the followed ones")

let asked = TripKeep.turn
TripKeep.clear()
TripKeep.put(mine, .media, Data("[1]".utf8), asked: asked)
check(kept(mine) == nil, "an answer from before signing out is not kept")

keep(mine); keep(other)
TripKeep.only([mine])
check(kept(mine) != nil && kept(other) == nil && kept(followed) != nil, "a trip that left the list goes")

TripKeep.forget(followed)
check(kept(followed) == nil && kept(mine) != nil, "a follow that ends goes")

keep(mine, #"[{"id":"a","caption":null},{"id":"b","caption":"oud"}]"#)
TripKeep.story(mine, mediaId: "a", text: "Ontbijt")
TripKeep.story(mine, mediaId: "b", text: nil)
let list = (try? JSONSerialization.jsonObject(with: TripKeep.get(mine, .media) ?? Data())) as? [[String: Any]] ?? []
check(list.count == 2 && list[0]["caption"] as? String == "Ontbijt" && list[1]["caption"] is NSNull, "a story just written stands in the kept list")

keep("../../elders")
check(kept("../../elders") == "[]" && FileManager.default.fileExists(atPath: home.appendingPathComponent("own/elders").path), "an id never leaves its folder")

try? FileManager.default.removeItem(at: home)
print(failures == 0 ? "all good" : "\(failures) failed")
exit(failures == 0 ? 0 : 1)
