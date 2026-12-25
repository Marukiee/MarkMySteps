import CoreGraphics

/// The sums behind zooming in sharply, the same as Android's SharpMath. Places on a photo are fractions, 0 to 1,
/// counted from its top left; moves (`pan`) are from the middle.
nonisolated enum SharpMath {
    /// How deep a photo may be zoomed at least, also when it has no more to show.
    static let zoom: CGFloat = 6
    static let deepestOfAll: CGFloat = 24
    /// Let go of below this, a photo goes back to its normal size: hardly zoomed in, a swipe would move it and not page.
    static let nearlyFit: CGFloat = 1.15
    /// How much around the view is read along with it, so a small move needs nothing new.
    static let margin: CGFloat = 0.15
    /// At most this many pixels in one piece: a phone stays under it, a large iPad may not.
    static let most: CGFloat = 16_000_000

    /// A point of the photo as you look at it, as a point of the file it was written in (the note of how to turn it: EXIF 1 to 8).
    static func toFile(_ p: CGPoint, _ orientation: Int) -> CGPoint {
        switch orientation {
        case 2: CGPoint(x: 1 - p.x, y: p.y)
        case 3: CGPoint(x: 1 - p.x, y: 1 - p.y)
        case 4: CGPoint(x: p.x, y: 1 - p.y)
        case 5: CGPoint(x: p.y, y: p.x)
        case 6: CGPoint(x: p.y, y: 1 - p.x)
        case 7: CGPoint(x: 1 - p.y, y: 1 - p.x)
        case 8: CGPoint(x: 1 - p.y, y: p.x)
        default: p
        }
    }

    static func toFile(_ r: CGRect, _ orientation: Int) -> CGRect {
        let a = toFile(CGPoint(x: r.minX, y: r.minY), orientation), b = toFile(CGPoint(x: r.maxX, y: r.maxY), orientation)
        return CGRect(x: min(a.x, b.x), y: min(a.y, b.y), width: abs(a.x - b.x), height: abs(a.y - b.y))
    }

    /// The other way round: a piece of the file, as a part of the photo as you look at it.
    static func toView(_ r: CGRect, _ orientation: Int) -> CGRect { toFile(r, orientation == 6 ? 8 : orientation == 8 ? 6 : orientation) }

    static func turned(_ orientation: Int) -> Bool { (5...8).contains(orientation) }

    /// How large a photo of this shape stands in `box` at zoom 1.
    static func fitted(_ ratio: CGFloat, in box: CGSize) -> CGSize {
        guard box.width > 0, box.height > 0, ratio > 0 else { return .zero }
        return box.width / box.height > ratio ? CGSize(width: box.height * ratio, height: box.height) : CGSize(width: box.width, height: box.width / ratio)
    }

    /// The part of the photo in view: `photo` is its size at zoom 1, in the middle of `box` and moved by `pan`. Nil when none of it is.
    static func inView(box: CGSize, photo: CGSize, zoom: CGFloat, pan: CGSize) -> CGRect? {
        let w = photo.width * zoom, h = photo.height * zoom
        guard w > 0, h > 0 else { return nil }
        let left = box.width / 2 + pan.width - w / 2, top = box.height / 2 + pan.height - h / 2
        let x0 = min(max(-left / w, 0), 1), y0 = min(max(-top / h, 0), 1)
        let x1 = min(max((box.width - left) / w, 0), 1), y1 = min(max((box.height - top) / h, 0), 1)
        return x1 > x0 && y1 > y0 ? CGRect(x: x0, y: y0, width: x1 - x0, height: y1 - y0) : nil
    }

    static func withMargin(_ r: CGRect) -> CGRect {
        r.insetBy(dx: -r.width * margin, dy: -r.height * margin).intersection(CGRect(x: 0, y: 0, width: 1, height: 1))
    }

    static func covers(_ outer: CGRect, _ inner: CGRect) -> Bool { outer.insetBy(dx: -1e-4, dy: -1e-4).contains(inner) }

    /// Every how many pixels of the file to read (1, 2, 4 or 8), with at least one for each pixel on screen.
    static func sample(_ filePixelsPerScreenPixel: CGFloat, filePixels: CGFloat = 0) -> Int {
        var s = 1
        while s < 8, filePixelsPerScreenPixel / CGFloat(s * 2) >= 1 || filePixels / CGFloat(s * s) > most { s *= 2 }
        return s
    }

    /// As far as the photo has something to show: each of its pixels two wide on screen, and never less than six times.
    static func deepest(fileWidth: CGFloat, photoWidth: CGFloat) -> CGFloat {
        photoWidth <= 0 ? zoom : min(max(2 * fileWidth / photoWidth, zoom), deepestOfAll)
    }

    /// The same, while the file may still be on its way: by the size the server gave, and as far as any when it gave none (0).
    static func limit(known: CGFloat, photoWidth: CGFloat) -> CGFloat { known > 0 ? deepest(fileWidth: known, photoWidth: photoWidth) : deepestOfAll }

    /// Keeps the edges of the photo out of the view: moved no further than what sticks out at each side.
    static func clamp(_ pan: CGSize, box: CGSize, photo: CGSize, zoom: CGFloat) -> CGSize {
        let x = max(0, (photo.width * zoom - box.width) / 2), y = max(0, (photo.height * zoom - box.height) / 2)
        return CGSize(width: min(x, max(-x, pan.width)), height: min(y, max(-y, pan.height)))
    }

    /// The move that keeps what is under `at` (from the middle of the box) in place while the zoom goes from one to the other.
    static func around(_ at: CGSize, pan: CGSize, from: CGFloat, to: CGFloat) -> CGSize {
        let k = from > 0 ? to / from : 1
        return CGSize(width: at.width - (at.width - pan.width) * k, height: at.height - (at.height - pan.height) * k)
    }
}
