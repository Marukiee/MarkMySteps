import Foundation

// Which piece of a photo file is read when zooming in (SharpMath.swift), the same cases as Android's SharpMathTest.
var failures = 0
func check(_ ok: Bool, _ what: String) { print(ok ? "ok   " : "FAIL ", what); if !ok { failures += 1 } }
func near(_ a: CGFloat, _ b: CGFloat) -> Bool { abs(a - b) < 1e-4 }
func near(_ a: CGPoint, _ b: CGPoint) -> Bool { near(a.x, b.x) && near(a.y, b.y) }
func near(_ a: CGRect, _ b: CGRect) -> Bool { near(a.origin, b.origin) && near(a.width, b.width) && near(a.height, b.height) }
func p(_ x: CGFloat, _ y: CGFloat) -> CGPoint { CGPoint(x: x, y: y) }

check(near(SharpMath.toFile(p(0, 0), 6), p(0, 1)) && near(SharpMath.toFile(p(1, 0), 6), p(0, 0)), "a portrait photo lies down in its file (EXIF 6)")
check(near(SharpMath.toFile(p(0, 0), 8), p(1, 0)) && near(SharpMath.toFile(p(0, 1), 8), p(0, 0)), "and the other way (EXIF 8)")
check(near(SharpMath.toFile(p(0, 0), 3), p(1, 1)) && near(SharpMath.toFile(p(0.2, 0.7), 1), p(0.2, 0.7)), "upside down, and as it is")
let r = CGRect(x: 0.1, y: 0.2, width: 0.3, height: 0.7)
check((1...8).allSatisfy { near(SharpMath.toView(SharpMath.toFile(r, $0), $0), r) }, "there and back is the same piece for every turn")

let box = CGSize(width: 1080, height: 2340), photo = CGSize(width: 1080, height: 1440)
check(near(SharpMath.inView(box: box, photo: photo, zoom: 1, pan: .zero)!, CGRect(x: 0, y: 0, width: 1, height: 1)), "the whole photo is in view at its normal size")
check(near(SharpMath.inView(box: box, photo: photo, zoom: 4, pan: .zero)!, CGRect(x: 0.375, y: 0.296875, width: 0.25, height: 0.40625)), "zoomed in, the middle is")
let corner = SharpMath.clamp(CGSize(width: 9999, height: 9999), box: box, photo: photo, zoom: 4)
check(near(SharpMath.inView(box: box, photo: photo, zoom: 4, pan: corner)!.origin, .zero), "moved to the corner, the corner is")
check(SharpMath.inView(box: CGSize(width: 100, height: 100), photo: CGSize(width: 100, height: 100), zoom: 2, pan: CGSize(width: 500, height: 0)) == nil, "nothing is in view of a photo moved away")
check(SharpMath.clamp(CGSize(width: 40, height: -80), box: box, photo: photo, zoom: 1) == .zero, "a photo that fits does not move")

check([0.5, 1.9, 2, 3.9, 4, 100].map { SharpMath.sample($0) } == [1, 1, 2, 2, 4, 8], "at least one pixel of the file for each on screen")
check(SharpMath.sample(1.9, filePixels: 15_000_000) == 1 && SharpMath.sample(1.9, filePixels: 30_000_000) == 2, "a piece for a very large screen is read smaller")
check(SharpMath.deepest(fileWidth: 3000, photoWidth: 1080) == 6 && near(SharpMath.deepest(fileWidth: 10800, photoWidth: 1080), 20) && SharpMath.deepest(fileWidth: 40000, photoWidth: 1080) == 24, "100 megapixels may be zoomed deeper than a small photo")
check(SharpMath.limit(known: 10800, photoWidth: 1080) == 20 && SharpMath.limit(known: 0, photoWidth: 1080) == 24, "as deep at once, before the file is in")
let at = CGSize(width: 200, height: -300), pan = CGSize(width: 50, height: 20), moved = SharpMath.around(at, pan: pan, from: 2, to: 5)
check(near((at.width - pan.width) / 2, (at.width - moved.width) / 5) && near((at.height - pan.height) / 2, (at.height - moved.height) / 5), "what is under the fingers stays there")
let m = SharpMath.withMargin(CGRect(x: 0, y: 0.4, width: 0.5, height: 0.6))
check(m.minX == 0 && near(m.maxY, 1) && SharpMath.covers(m, CGRect(x: 0, y: 0.4, width: 0.5, height: 0.6)) && !SharpMath.covers(CGRect(x: 0, y: 0.4, width: 0.5, height: 0.6), m), "a piece with a margin stays inside the photo")
check(SharpMath.fitted(0.5, in: CGSize(width: 100, height: 100)) == CGSize(width: 50, height: 100) && SharpMath.fitted(2, in: CGSize(width: 100, height: 100)) == CGSize(width: 100, height: 50), "the photo fits in the room there is")

print(failures == 0 ? "all good" : "\(failures) failed")
exit(failures == 0 ? 0 : 1)
