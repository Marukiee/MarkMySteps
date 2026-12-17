import CoreImage
import CryptoKit
import ImageIO
import UIKit

/// The files of photos opened in the viewer, as they were taken. A photo on screen is a smaller copy in memory (a 100
/// megapixel one would take 400 MB); zooming in reads the piece in view from here at full size. The last ones stay on the
/// phone, so a photo opened before is in HDR and sharp at once. As Android's Originals.
nonisolated enum Originals {
    private static let limit = 400 * 1024 * 1024
    private static let dir: URL = {
        let d = FileManager.default.urls(for: .cachesDirectory, in: .userDomainMask)[0].appendingPathComponent("originals", isDirectory: true)
        try? FileManager.default.createDirectory(at: d, withIntermediateDirectories: true)
        return d
    }()

    static func wanted(_ key: String) -> Bool { key.hasSuffix("/original") }

    private static func at(_ key: String) -> URL {
        dir.appendingPathComponent(Insecure.SHA1.hash(data: Data(key.utf8)).map { String(format: "%02x", $0) }.joined())
    }

    static func file(_ key: String) -> URL? {
        guard wanted(key) else { return nil }
        let url = at(key)
        guard FileManager.default.fileExists(atPath: url.path) else { return nil }
        try? FileManager.default.setAttributes([.modificationDate: Date()], ofItemAtPath: url.path)
        return url
    }

    /// Takes over a file that just came in.
    static func take(_ key: String, _ file: URL) {
        guard wanted(key) else { return }
        try? FileManager.default.removeItem(at: at(key))
        try? FileManager.default.moveItem(at: file, to: at(key))
        let keys: Set<URLResourceKey> = [.fileSizeKey, .contentModificationDateKey]
        let files = ((try? FileManager.default.contentsOfDirectory(at: dir, includingPropertiesForKeys: Array(keys))) ?? []).compactMap { url -> (URL, Int, Date)? in
            guard let v = try? url.resourceValues(forKeys: keys) else { return nil }
            return (url, v.fileSize ?? 0, v.contentModificationDate ?? .distantPast)
        }.sorted { $0.2 > $1.2 }
        var total = 0
        for (i, f) in files.enumerated() { total += f.1; if i > 0 && total > limit { try? FileManager.default.removeItem(at: f.0) } }
    }

    static func clear() { for url in (try? FileManager.default.contentsOfDirectory(at: dir, includingPropertiesForKeys: nil)) ?? [] { try? FileManager.default.removeItem(at: url) } }
}

/// How far the originals on their way are, for the small ring in the viewer: 0 to 1, or -1 when the server did not say how
/// large the file is.
@Observable final class OriginalsProgress {
    static let shared = OriginalsProgress()
    fileprivate(set) var parts: [String: Double] = [:]
    func part(_ key: String, _ value: Double?) { if parts[key] != value { parts[key] = value } }
}

/// Tells how much of a download is in, by whole percents: a file comes in thousands of small pieces.
nonisolated final class DownloadWatch: NSObject, URLSessionTaskDelegate, @unchecked Sendable {
    private let step: @Sendable (Double) -> Void
    private var seen: NSKeyValueObservation?
    private var last = -2

    init(_ step: @escaping @Sendable (Double) -> Void) { self.step = step }

    func urlSession(_ session: URLSession, didCreateTask task: URLSessionTask) {
        seen = task.observe(\.countOfBytesReceived) { [weak self] task, _ in
            guard let self else { return }
            let all = task.countOfBytesExpectedToReceive, part = all > 0 ? min(Double(task.countOfBytesReceived) / Double(all), 1) : -1
            let now = part < 0 ? -1 : Int(part * 100)
            guard now != last else { return }
            last = now
            step(part)
        }
    }
}

/// A piece of a photo at full size: `part` is where it goes on the photo as you look at it.
struct SharpPiece {
    let image: UIImage
    let part: CGRect
    let sample: Int
}

/// A photo file opened to read pieces from. Only the piece is ever unpacked, never the whole photo.
nonisolated final class SharpSource: Sendable {
    /// Of the photo as you look at it, in pixels.
    let width: CGFloat
    let height: CGFloat
    private let fileWidth: CGFloat
    private let fileHeight: CGFloat
    private let orientation: Int
    nonisolated(unsafe) private let source: CGImageSource
    /// How much brighter each spot is on a screen that can show it, when the photo has that.
    nonisolated(unsafe) private let gain: CIImage?
    nonisolated(unsafe) private let context = CIContext(options: [.cacheIntermediates: false])

    init?(_ url: URL) {
        guard let source = CGImageSourceCreateWithURL(url as CFURL, [kCGImageSourceShouldCache: false] as CFDictionary),
              let p = CGImageSourceCopyPropertiesAtIndex(source, 0, nil) as? [CFString: Any],
              let w = p[kCGImagePropertyPixelWidth] as? CGFloat, let h = p[kCGImagePropertyPixelHeight] as? CGFloat, w > 0, h > 0 else { return nil }
        self.source = source
        fileWidth = w; fileHeight = h
        orientation = (p[kCGImagePropertyOrientation] as? Int).flatMap { (1...8).contains($0) ? $0 : nil } ?? 1
        width = SharpMath.turned(orientation) ? h : w
        height = SharpMath.turned(orientation) ? w : h
        let map = CIImage(contentsOf: url, options: [.auxiliaryHDRGainMap: true])
        gain = map.map { $0.extent.isEmpty || $0.extent.isInfinite } == false ? map : nil
    }

    @concurrent static func open(_ url: URL) async -> SharpSource? { SharpSource(url) }

    /// The piece `part`, read at one in `sample` pixels; nil when the file cannot give it.
    @concurrent func piece(_ part: CGRect, sample: Int) async -> SharpPiece? {
        var options: [CFString: Any] = [kCGImageSourceShouldCache: false, kCGImageSourceShouldCacheImmediately: false]
        if sample > 1 { options[kCGImageSourceSubsampleFactor] = sample }
        guard let whole = CGImageSourceCreateImageAtIndex(source, 0, options as CFDictionary) else { return nil }
        // What it really gives: a file that cannot be read smaller comes whole.
        let w = CGFloat(whole.width), h = CGFloat(whole.height)
        let f = SharpMath.toFile(part, orientation)
        let rect = CGRect(x: f.minX * w, y: f.minY * h, width: f.width * w, height: f.height * h).integral.intersection(CGRect(x: 0, y: 0, width: w, height: h))
        guard rect.width >= 1, rect.height >= 1, let cut = whole.cropping(to: rect) else { return nil }
        guard let drawn = bright(cut, rect, CGSize(width: w, height: h)) ?? plain(cut) else { return nil }
        let real = CGRect(x: rect.minX / w, y: rect.minY / h, width: rect.width / w, height: rect.height / h)
        return SharpPiece(image: UIImage(cgImage: drawn, scale: 1, orientation: Self.turns[orientation] ?? .up), part: SharpMath.toView(real, orientation), sample: sample)
    }

    /// Unpacked here, off the main thread, in the photo's own colours.
    private func plain(_ cut: CGImage) -> CGImage? {
        let deep = cut.bitsPerComponent > 8
        guard let space = cut.colorSpace, space.model == .rgb, let c = CGContext(
            data: nil, width: cut.width, height: cut.height, bitsPerComponent: deep ? 16 : 8, bytesPerRow: 0, space: space,
            bitmapInfo: deep ? CGImageAlphaInfo.premultipliedLast.rawValue : CGImageAlphaInfo.noneSkipLast.rawValue) else { return cut }
        c.draw(cut, in: CGRect(x: 0, y: 0, width: cut.width, height: cut.height))
        return c.makeImage()
    }

    /// With the same light as the photo under it: its gain map cut to the same piece. Nil for a photo without one.
    private func bright(_ cut: CGImage, _ rect: CGRect, _ size: CGSize) -> CGImage? {
        guard let gain else { return nil }
        let sx = gain.extent.width / size.width, sy = gain.extent.height / size.height
        let from = CGRect(x: rect.minX * sx, y: gain.extent.height - rect.maxY * sy, width: rect.width * sx, height: rect.height * sy)
        let map = gain.clampedToExtent().cropped(to: from).transformed(by: CGAffineTransform(translationX: -from.minX, y: -from.minY))
        let lit = CIImage(cgImage: cut).applyingGainMap(map)
        let space = CGColorSpace(name: CGColorSpace.extendedLinearDisplayP3)!
        return context.createCGImage(lit, from: CGRect(x: 0, y: 0, width: cut.width, height: cut.height), format: .RGBAh, colorSpace: space)
    }

    private static let turns: [Int: UIImage.Orientation] = [1: .up, 2: .upMirrored, 3: .down, 4: .downMirrored, 5: .leftMirrored, 6: .right, 7: .rightMirrored, 8: .left]
}
