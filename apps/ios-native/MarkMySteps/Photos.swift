import AVFoundation
import CryptoKit
import SwiftUI
import UIKit

/// Photos kept on the phone once fetched (thumbnails and previews, not originals or faces), as Android's PhotoDisk:
/// a photo seen before reads from here straight away, before anything waits for the network.
enum PhotoDisk {
    nonisolated private static let dir: URL = {
        let d = FileManager.default.urls(for: .cachesDirectory, in: .userDomainMask)[0].appendingPathComponent("photos", isDirectory: true)
        try? FileManager.default.createDirectory(at: d, withIntermediateDirectories: true)
        return d
    }()
    /// About 400 MB; the least recently used go first.
    nonisolated private static let limit = 400 * 1024 * 1024
    nonisolated(unsafe) private static var writes = 0

    nonisolated static func wanted(_ key: String) -> Bool { !key.hasSuffix("/original") && !key.hasPrefix("avatar/") }

    /// Photos of followed trips live apart, one folder per follow: signing out empties the account's photos
    /// (`clear`) and leaves these, and unfollowing a trip takes its folder.
    nonisolated private static let followDir: URL = {
        let d = FileManager.default.urls(for: .cachesDirectory, in: .userDomainMask)[0].appendingPathComponent("photos-follow", isDirectory: true)
        try? FileManager.default.createDirectory(at: d, withIntermediateDirectories: true)
        return d
    }()
    nonisolated private static let followLimit = 300 * 1024 * 1024

    nonisolated private static func file(_ key: String) -> URL {
        let hash = Insecure.SHA1.hash(data: Data(key.utf8)).map { String(format: "%02x", $0) }.joined()
        // "follow~<key>~<photo>/<size>": the follow's own folder.
        if let id = key.split(separator: "/", maxSplits: 1).first, let follow = FollowLogic.parseId(String(id)) {
            let folder = followDir.appendingPathComponent(follow.key, isDirectory: true)
            try? FileManager.default.createDirectory(at: folder, withIntermediateDirectories: true)
            return folder.appendingPathComponent(hash)
        }
        return dir.appendingPathComponent(hash)
    }

    nonisolated static func get(_ key: String) -> Data? {
        guard wanted(key) else { return nil }
        let url = file(key)
        guard let data = try? Data(contentsOf: url) else { return nil }
        try? FileManager.default.setAttributes([.modificationDate: Date()], ofItemAtPath: url.path)
        return data
    }

    nonisolated static func put(_ key: String, _ data: Data) {
        guard wanted(key) else { return }
        try? data.write(to: file(key), options: .atomic)
        writes += 1
        if writes % 150 == 1 { Task.detached(priority: .background) { trim(); trimFollow() } }
    }

    /// The kept photos of one followed trip, when it is not followed any more.
    nonisolated static func removeFollow(_ key: String) { try? FileManager.default.removeItem(at: followDir.appendingPathComponent(key, isDirectory: true)) }

    nonisolated private static func trimFollow() {
        let keys: [URLResourceKey] = [.fileSizeKey, .contentModificationDateKey]
        guard let walker = FileManager.default.enumerator(at: followDir, includingPropertiesForKeys: keys) else { return }
        var items: [(URL, Int, Date)] = []
        for case let url as URL in walker {
            guard let v = try? url.resourceValues(forKeys: Set(keys)), v.fileSize != nil else { continue }
            items.append((url, v.fileSize ?? 0, v.contentModificationDate ?? .distantPast))
        }
        var total = items.reduce(0) { $0 + $1.1 }
        guard total > followLimit else { return }
        items.sort { $0.2 < $1.2 }
        for item in items where total > followLimit * 8 / 10 {
            try? FileManager.default.removeItem(at: item.0)
            total -= item.1
        }
    }

    nonisolated static func remove(_ key: String) { try? FileManager.default.removeItem(at: file(key)) }

    nonisolated static func clear() { for url in (try? FileManager.default.contentsOfDirectory(at: dir, includingPropertiesForKeys: nil)) ?? [] { try? FileManager.default.removeItem(at: url) } }

    nonisolated private static func trim() {
        let keys: [URLResourceKey] = [.fileSizeKey, .contentModificationDateKey]
        guard let files = try? FileManager.default.contentsOfDirectory(at: dir, includingPropertiesForKeys: keys) else { return }
        var items = files.compactMap { url -> (URL, Int, Date)? in
            guard let v = try? url.resourceValues(forKeys: Set(keys)) else { return nil }
            return (url, v.fileSize ?? 0, v.contentModificationDate ?? .distantPast)
        }
        var total = items.reduce(0) { $0 + $1.1 }
        guard total > limit else { return }
        items.sort { $0.2 < $1.2 }
        for item in items where total > limit * 8 / 10 {
            try? FileManager.default.removeItem(at: item.0)
            total -= item.1
        }
    }
}

/// Photos from the server: kept in memory while the app runs, six downloads at a time.
final class ImageLoader {
    static let shared = ImageLoader()

    private let cache: NSCache<NSString, UIImage> = {
        let c = NSCache<NSString, UIImage>()
        c.totalCostLimit = 128 * 1024 * 1024
        return c
    }()
    private var inFlight: [String: Task<UIImage?, Never>] = [:]
    /// A timeline asks for a hundred photos at once; six at a time is what the server likes.
    private let lanes = 6
    private var running = 0
    private var waiting: [CheckedContinuation<Void, Never>] = []

    /// The file of an original on its way, and how many wait for it.
    private final class Fetch {
        let task: Task<URL?, Never>
        var askers = 0
        init(_ task: Task<URL?, Never>) { self.task = task }
    }
    private var files: [String: Fetch] = [:]

    /// Decoding happens off the main thread. HDR originals keep their gain map,
    /// so the viewer can show them bright; an original of 50 megapixels is
    /// brought down to about a screen and a half.
    @concurrent nonisolated private static func decode(_ data: Data, original: Bool) async -> UIImage? {
        var config = UIImageReader.Configuration()
        config.prefersHighDynamicRange = true
        #if targetEnvironment(simulator)
        // The simulator reads such a photo as all black; the Mac itself reads the same file well.
        config.prefersHighDynamicRange = false
        #endif
        config.preparesImagesForDisplay = true
        if original { config.preferredThumbnailSize = CGSize(width: 2400, height: 2400) }
        return await UIImageReader(configuration: config).image(data: data)
    }

    func clear() {
        // An original still on its way belongs to nobody any more: it would be written after everything was thrown away.
        files.values.forEach { $0.task.cancel() }
        files.removeAll()
        cache.removeAllObjects(); tones.removeAll()
        Task.detached(priority: .utility) { PhotoDisk.clear(); Originals.clear() }
    }

    /// Drops one picture (a new avatar), so it is fetched again.
    func forget(_ key: String) { cache.removeObject(forKey: key as NSString); PhotoDisk.remove(key) }

    /// A photo kept on the phone, read and decoded off the main thread.
    @concurrent nonisolated private static func fromDisk(_ key: String) async -> UIImage? {
        guard let data = PhotoDisk.get(key) else { return nil }
        return await decode(data, original: false)
    }

    private var tones: [String: Color] = [:]

    /// The lively colour of a photo, for surfaces that should belong to it: as Android's Palette vibrant swatch and
    /// the web, the colourful pixels that are not too dark or light are grouped by hue, and the group that weighs
    /// most (many pixels, strong colour) gives its average. A photo without them gives its average.
    func tone(_ id: String) async -> Color? {
        if let hit = tones[id] { return hit }
        guard let image = await load(id, "thumbnail"), let tone = await Self.lively(image) else { return nil }
        tones[id] = tone
        return tone
    }

    @concurrent nonisolated private static func lively(_ image: UIImage) async -> Color? {
        guard let cg = image.cgImage else { return nil }
        let side = 32
        var px = [UInt8](repeating: 0, count: side * side * 4)
        let ok: Bool = px.withUnsafeMutableBytes { buf in
            guard let ctx = CGContext(data: buf.baseAddress, width: side, height: side, bitsPerComponent: 8, bytesPerRow: side * 4,
                                      space: CGColorSpaceCreateDeviceRGB(), bitmapInfo: CGImageAlphaInfo.premultipliedLast.rawValue) else { return false }
            ctx.interpolationQuality = .medium
            ctx.draw(cg, in: CGRect(x: 0, y: 0, width: side, height: side))
            return true
        }
        guard ok else { return nil }
        var bins = [(r: Double, g: Double, b: Double, w: Double)](repeating: (0, 0, 0, 0), count: 12)
        var ar = 0.0, ag = 0.0, ab = 0.0, aw = 0.0
        for i in stride(from: 0, to: px.count, by: 4) {
            let r = Double(px[i]) / 255, g = Double(px[i + 1]) / 255, b = Double(px[i + 2]) / 255
            let mx = max(r, g, b), mn = min(r, g, b), l = (mx + mn) / 2, d = mx - mn
            let s = d == 0 ? 0 : d / (1 - abs(2 * l - 1))
            let w = 1 + d * 3
            ar += r * w; ag += g * w; ab += b * w; aw += w
            guard s >= 0.35, l >= 0.2, l <= 0.8 else { continue }
            var h = mx == r ? (g - b) / d : mx == g ? (b - r) / d + 2 : (r - g) / d + 4
            h = (h * 60 + 360).truncatingRemainder(dividingBy: 360)
            let k = Int(h / 30) % 12, vw = s * s
            bins[k].r += r * vw; bins[k].g += g * vw; bins[k].b += b * vw; bins[k].w += vw
        }
        let best = bins.max { $0.w < $1.w }!
        // A handful of colourful pixels is no colour of the photo: then its average.
        if best.w > Double(side * side) * 0.01 { return Color(red: best.r / best.w, green: best.g / best.w, blue: best.b / best.w) }
        guard aw > 0 else { return nil }
        return Color(red: ar / aw, green: ag / aw, blue: ab / aw)
    }

    func cached(_ id: String, _ size: String) -> UIImage? { cache.object(forKey: "\(id)/\(size)" as NSString) }

    /// `size` is the server's rendition: "thumbnail" for grids, "preview" for a screen,
    /// "original" for the file as taken, the one that still carries an HDR gain map.
    /// `first`: the photo just opened goes before the tiles that still wait.
    func load(_ id: String, _ size: String, first: Bool = false) async -> UIImage? {
        guard size == "original" else { return await load(key: "\(id)/\(size)", path: "/api/media/\(id)/thumbnail?size=\(size)", first: first) }
        let key = "\(id)/original"
        if let hit = cache.object(forKey: key as NSString) { return hit }
        guard let url = await originalFile(id), !Task.isCancelled else { return nil }
        if let hit = cache.object(forKey: key as NSString) { return hit }
        guard let image = await Self.read(url) else { return nil }
        keep(image, key)
        return image
    }

    /// The file of a photo as it was taken, there before a picture is made of it, so zooming in can start on it; fetched
    /// again when it is no longer on the phone. One fetch for everyone who asks, outside the queue of small photos; it stops
    /// when nobody waits for it any more.
    func originalFile(_ id: String) async -> URL? {
        let key = "\(id)/original"
        if let url = Originals.file(key) { return url }
        let fetch = files[key] ?? start(key, "/api/media/\(id)/thumbnail?size=original")
        fetch.askers += 1
        return await withTaskCancellationHandler { await fetch.task.value } onCancel: { Task { await self.leave(key, fetch) } }
    }

    private func start(_ key: String, _ path: String) -> Fetch {
        let fetch = Fetch(Task {
            defer { files[key] = nil; OriginalsProgress.shared.part(key, nil) }
            OriginalsProgress.shared.part(key, 0)
            let watch = DownloadWatch { part in Task { @MainActor in if self.files[key] != nil { OriginalsProgress.shared.part(key, part) } } }
            guard let (temp, _) = try? await Api.shared.file(path, watch: watch) else { return nil }
            guard !Task.isCancelled else { try? FileManager.default.removeItem(at: temp); return nil }
            return await Self.keepFile(key, temp)
        })
        files[key] = fetch
        return fetch
    }

    /// One waits no longer. A moment later, so a photo fetched ahead goes on when it is the one you swiped to.
    private func leave(_ key: String, _ fetch: Fetch) async {
        fetch.askers -= 1
        try? await Task.sleep(for: .milliseconds(400))
        if fetch.askers <= 0 { fetch.task.cancel() }
    }

    @concurrent nonisolated private static func keepFile(_ key: String, _ temp: URL) async -> URL? { Originals.take(key, temp); return Originals.file(key) }

    @concurrent nonisolated private static func read(_ url: URL) async -> UIImage? {
        guard let data = try? Data(contentsOf: url, options: .mappedIfSafe) else { return nil }
        return await decode(data, original: true)
    }

    /// A person's avatar, from /api/users/:id/avatar.
    func avatar(_ userId: String) async -> UIImage? {
        await load(key: "avatar/\(userId)", path: "/api/users/\(userId)/avatar")
    }

    /// Your own new photo: shown from memory at once, and asked of the server itself once. A face may be kept for an
    /// hour, and the system then went on answering with the old one, also after the app was closed.
    func replaceAvatar(_ userId: String, with jpeg: Data) async {
        if let image = UIImage(data: jpeg) { keep(image, "avatar/\(userId)") }
        _ = await Api.shared.bytes("/api/users/\(userId)/avatar", fresh: true)
    }

    private func load(key: String, path: String, first: Bool = false) async -> UIImage? {
        if let hit = cache.object(forKey: key as NSString) { return hit }
        if let task = inFlight[key] { return await task.value }
        let task = Task<UIImage?, Never> {
            // A photo already kept on the phone never waits in the queue behind those that still come from the
            // server: on a cold start that queue made every kept cover look as if it loaded.
            if let kept = await Self.fromDisk(key) {
                keep(kept, key)
                return kept
            }
            await acquire(first)
            defer { release() }
            guard let data = await Api.shared.bytes(path) else { return nil }
            guard let image = await Self.decode(data, original: false) else { return nil }
            keep(image, key)
            Task.detached(priority: .utility) { PhotoDisk.put(key, data) }
            return image
        }
        inFlight[key] = task
        let image = await task.value
        inFlight[key] = nil
        return image
    }

    private func keep(_ image: UIImage, _ key: String) {
        let cost = Int(image.size.width * image.size.height * image.scale * image.scale * 4)
        cache.setObject(image, forKey: key as NSString, cost: cost)
    }

    private func acquire(_ first: Bool) async {
        if running < lanes { running += 1; return }
        await withCheckedContinuation { if first { waiting.insert($0, at: 0) } else { waiting.append($0) } }
    }

    private func release() {
        if waiting.isEmpty { running -= 1 } else { waiting.removeFirst().resume() }
    }
}

/// A photo from the server on a quiet tone until it is there. Already in memory, or read from the phone a moment
/// later (within 250 ms), it simply shows; only a photo that really comes over the network fades in. With more than
/// one candidate, a photo that does not load gives way to the next one (one broken photo made a stop flicker).
struct RemotePhoto: View {
    let ids: [String]
    var size = "thumbnail"
    /// Stands in, as a cover in this colour, when the photo cannot be loaded.
    var missing: Color?
    @State private var image: UIImage?
    @State private var failed = false

    init(id: String, size: String = "thumbnail", missing: Color? = nil) {
        self.ids = [id]
        self.size = size
        self.missing = missing
        _image = State(initialValue: ImageLoader.shared.cached(id, size))
    }

    /// The first of `ids` that loads.
    init(ids: [String], size: String = "thumbnail") {
        self.ids = ids
        self.size = size
        _image = State(initialValue: ids.lazy.compactMap { ImageLoader.shared.cached($0, size) }.first)
    }

    var body: some View {
        Rectangle()
            .fill(Brand.sunken)
            .overlay {
                if let image {
                    Image(uiImage: image).resizable().scaledToFill().transition(.opacity)
                } else if failed, let missing {
                    ColourCover(color: missing)
                }
            }
            .clipped()
            .task(id: "\(ids.first ?? "")/\(ids.count)/\(size)/\(FollowStore.shared.unlocks)") {
                if let first = ids.first, let hit = ImageLoader.shared.cached(first, size) { image = hit; return }
                let born = Date()
                // Not there because the connection dropped: again after a while, as long as it is on screen. It used to
                // stay an empty tile until the page was opened anew.
                for wait in [4, 10, 25, 60, 0] {
                    for id in ids.prefix(8) {
                        guard let loaded = await ImageLoader.shared.load(id, size) else { continue }
                        if Date().timeIntervalSince(born) < 0.25 || image != nil {
                            image = loaded
                        } else {
                            withAnimation(.easeOut(duration: 0.25)) { image = loaded }
                        }
                        return
                    }
                    guard !Task.isCancelled else { return }
                    failed = true
                    guard wait > 0, (try? await Task.sleep(for: .seconds(wait))) != nil else { return }
                }
            }
    }
}

/// A person as a round face: their avatar once it is there, their initial on their colour until then.
struct Avatar: View {
    let userId: String?
    let hasAvatar: Bool
    let initial: String
    let color: Color
    var ink: Color = .white
    var size: CGFloat
    /// No account (a guest): the outline of a person, a curve and a circle, not a letter. A "G" read as Google (Mark).
    var person = false
    @State private var image: UIImage?

    var body: some View {
        Group {
            if person {
                Image(systemName: "person").font(.system(size: size * 0.42, weight: .medium))
            } else {
                Text(initial).font(.outfit(size * 0.4, 700))
            }
        }
            .foregroundStyle(ink)
            .frame(width: size, height: size)
            .background(color, in: .circle)
            .overlay {
                if let image {
                    Image(uiImage: image).resizable().scaledToFill().frame(width: size, height: size).clipShape(.circle).transition(.opacity)
                }
            }
            .task(id: "\(userId ?? "")/\(hasAvatar)/\(Store.shared.version)") {
                guard let userId, hasAvatar else { image = nil; return }
                if let hit = ImageLoader.shared.cached("avatar", userId) { image = hit; return }
                let born = Date()
                let loaded = await ImageLoader.shared.avatar(userId)
                if Date().timeIntervalSince(born) < 0.25 { image = loaded } else { withAnimation(.easeOut(duration: 0.25)) { image = loaded } }
            }
    }
}

/// The tone of a trip's cover: sampled from its photo, else the trip's own colour.
struct CoverTone<Content: View>: View {
    let trip: Trip
    @ViewBuilder let content: (Color) -> Content
    @State private var tone: Color?

    var body: some View {
        // A nearly grey cover has no hue to lend: the trip's own colour then.
        content(Vibe.toneOf(tone, fallback: trip.color))
            .animation(.easeInOut(duration: 0.4), value: tone)
            .task(id: trip.coverId) {
                guard let id = trip.coverId else { return }
                tone = await ImageLoader.shared.tone(id)
            }
    }
}

/// A trip's cover: its photo from the server, or the drawn landscape of the demo.
struct CoverView: View {
    let trip: Trip
    var size = "thumbnail"

    var body: some View {
        if let id = trip.coverId {
            RemotePhoto(id: id, size: size)
        } else if let scene = trip.cover {
            LandscapeView(scene: scene)
        } else {
            // A real trip without a cover photo: its own colour with the compass, never a drawn landscape.
            ColourCover(color: trip.color)
        }
    }
}

/// A trip's colour from light to deep, with the compass large and faint in the corner.
struct ColourCover: View {
    let color: Color
    var body: some View {
        GeometryReader { geo in
            let side = max(geo.size.width, geo.size.height) * 0.8
            ZStack(alignment: .topTrailing) {
                LinearGradient(colors: [color, color.mix(with: Color(hex: 0x1B2440), by: 0.55)], startPoint: .topLeading, endPoint: .bottomTrailing)
                CompassLogo(size: side, color: .white, lineWidth: 1.3)
                    .rotationEffect(.degrees(-12))
                    .opacity(0.16)
                    .offset(x: side * 0.27, y: -side * 0.14)
            }
            .frame(width: geo.size.width, height: geo.size.height)
            .clipped()
        }
    }
}

/// One photo of a day, real or drawn.
struct MediaView: View {
    let media: Media
    var size = "thumbnail"

    var body: some View {
        if let scene = media.scene {
            LandscapeView(scene: scene)
        } else {
            RemotePhoto(id: media.id, size: size)
                .overlay(alignment: .topTrailing) {
                    if media.video {
                        // A video in the timeline: its still with a play badge.
                        Image(systemName: "play.fill")
                            .font(.system(size: 11, weight: .bold))
                            .foregroundStyle(.white)
                            .frame(width: 26, height: 26)
                            .background(.black.opacity(0.45), in: .circle)
                            .padding(8)
                            .accessibilityLabel("Video")
                    }
                }
        }
    }
}

/// Which photos the viewer pages through (the whole trip, or one pin's photos from the map), and where it starts.
struct ViewerItem: Identifiable {
    let trip: Trip
    let photos: [Media]
    let start: Media
    /// Opened from a pin on the map: the transition source it grows out of and closes back into, instead of the tile
    /// of the photo on show.
    var source: String? = nil
    var id: String { start.id }
}

/// One photo that can be pinched (6x, or as deep as it has pixels) or double-tapped (2.5x around the tap) bigger
/// and moved around while big, kept inside its edges. It opens on the thumbnail the
/// timeline already has, then the preview, then the original with its HDR gain map.
/// Zoomed in further than that copy is sharp, the piece in view is read from the photo's own file and lies over it. How deep
/// it goes does not wait for that file: blurry at first, sharp once it is in.
struct ZoomablePhoto: View {
    let media: Media
    /// The photo on show; the ones beside it wait with their original until this one has its own.
    let active: Bool
    /// The photo that is zoomed in, for the whole viewer. One that goes away behind the scenes leaves another's alone.
    @Binding var zoomedId: String?
    /// The photo whose file is waited for while zoomed in, for the small ring.
    @Binding var fetching: String?
    /// A tap that no second one followed.
    var onTap: () -> Void = {}
    /// Every tap, at once: whether it closed something, and is done with that.
    var onTouch: () -> Bool = { false }
    @State private var image: UIImage?
    @State private var scale: CGFloat = 1
    @State private var base: CGFloat = 1
    @State private var offset: CGSize = .zero
    @State private var lastOffset: CGSize = .zero
    @State private var box: CGSize = .zero
    /// Where the two fingers came down, from the middle: what lies there stays there.
    @State private var pinch: CGSize?
    /// What the finger had moved when the pinch ended: moving on starts from there.
    @State private var dragZero: CGSize = .zero
    @State private var sharp: SharpPiece?
    @State private var source: SharpSource?
    /// The file could not be had (no connection): tried again after a few seconds, not at every move.
    @State private var missed = Date.distantPast
    @State private var reading = false
    @State private var closed = false
    @Environment(\.displayScale) private var displayScale

    init(media: Media, active: Bool, zoomedId: Binding<String?>, fetching: Binding<String?>, onTap: @escaping () -> Void = {}, onTouch: @escaping () -> Bool = { false }) {
        self.media = media
        self.active = active
        _zoomedId = zoomedId
        _fetching = fetching
        self.onTap = onTap
        self.onTouch = onTouch
        // Whatever is already in memory shows at once: no spinner, no wait.
        let cache = ImageLoader.shared
        _image = State(initialValue: cache.cached(media.id, "original") ?? cache.cached(media.id, "preview") ?? cache.cached(media.id, "thumbnail"))
    }

    var body: some View {
        ZStack {
            if media.scene != nil {
                MediaView(media: media).aspectRatio(media.ratio, contentMode: .fit)
            } else if let image {
                Image(uiImage: image)
                    .resizable()
                    .scaledToFit()
                    .allowedDynamicRange(.high)
                    .overlay {
                        if let sharp {
                            GeometryReader { geo in
                                Image(uiImage: sharp.image)
                                    .resizable()
                                    .allowedDynamicRange(.high)
                                    .frame(width: sharp.part.width * geo.size.width, height: sharp.part.height * geo.size.height)
                                    .offset(x: sharp.part.minX * geo.size.width, y: sharp.part.minY * geo.size.height)
                            }
                            .transition(.identity)
                        }
                    }
            } else {
                // The photo's own shape while it loads, so nothing jumps when it arrives.
                Rectangle().fill(.white.opacity(0.06)).aspectRatio(media.ratio, contentMode: .fit)
            }
        }
        .scaleEffect(scale)
        .offset(offset)
        .frame(maxWidth: .infinity, maxHeight: .infinity)
        .contentShape(.rect)
        .onGeometryChange(for: CGSize.self) { $0.size } action: { box = $0 }
        .gesture(
            MagnifyGesture()
                .onChanged { v in
                    let at = pinch ?? CGSize(width: v.startLocation.x - box.width / 2, height: v.startLocation.y - box.height / 2)
                    if pinch == nil { pinch = at; lastOffset = offset }
                    // Never back from where the last pinch got to, when the file turns out to have less.
                    scale = min(max(deepest, base), max(1, base * v.magnification))
                    offset = SharpMath.around(at, pan: lastOffset, from: base, to: scale)
                    // From the first moment: two fingers on a photo never turn the page as well.
                    if scale > 1.01 { told(true) }
                    sharpen()
                }
                .onEnded { _ in
                    base = scale; pinch = nil
                    withAnimation(.spring(duration: 0.3)) {
                        if scale < SharpMath.nearlyFit { reset() } else { offset = clamped(offset); lastOffset = offset }
                    }
                    told(scale > 1.01)
                    sharpen()
                }
        )
        .simultaneousGesture(
            DragGesture(minimumDistance: 0)
                .onChanged { v in
                    // While two fingers pinch, the pinch alone places the photo.
                    if pinch != nil { dragZero = v.translation; return }
                    offset = CGSize(width: lastOffset.width + v.translation.width - dragZero.width, height: lastOffset.height + v.translation.height - dragZero.height)
                    sharpen()
                }
                .onEnded { _ in
                    dragZero = .zero
                    guard pinch == nil else { return }
                    withAnimation(.spring(duration: 0.3)) { offset = clamped(offset) }
                    lastOffset = offset
                    sharpen()
                },
            isEnabled: scale > 1.01
        )
        .simultaneousGesture(TapGesture().onEnded { closed = onTouch() })
        // Two taps only zoom. One shows or hides the buttons, once no second one has come: at once made them go and
        // come back with every double tap. Beside the drag, which has the finger from the start once the photo is zoomed.
        .simultaneousGesture(
            SpatialTapGesture(count: 2).onEnded { zoom(at: $0.location) }
                .exclusively(before: TapGesture().onEnded { if !closed { onTap() } })
        )
        .task(id: media.id) {
            guard media.scene == nil else { return }
            if let quick = await ImageLoader.shared.load(media.id, "preview", first: true), image == nil || image!.size.width < quick.size.width {
                image = quick
            }
        }
        // At the same time: HDR is only in the original, and waiting for the preview first was time lost.
        .task(id: active) {
            guard active, media.scene == nil else { return }
            if let full = await ImageLoader.shared.load(media.id, "original") { image = full }
            sharpen()
        }
        .onDisappear { reset(); source = nil }
    }

    /// In around the spot that was tapped, and back out again.
    private func zoom(at point: CGPoint) {
        withAnimation(.spring(duration: 0.25)) {
            if scale > 1.01 {
                reset()
            } else {
                let target: CGFloat = 2.5
                let dx = (box.width / 2 - point.x) * (target - 1)
                let dy = (box.height / 2 - point.y) * (target - 1)
                scale = target; base = target
                offset = clamped(CGSize(width: dx, height: dy)); lastOffset = offset
                told(true)
            }
        }
        sharpen()
    }

    /// Reads the piece in view when the copy on screen is not sharp enough for it, one at a time: what moved on in the
    /// meantime is looked at once more when it is there.
    private func sharpen() {
        // Zoomed out and in again while its file is still coming: the ring comes back with it.
        if reading, source == nil, scale > 1.01 { fetching = media.id }
        guard !reading, media.scene == nil, scale > 1.01, let image, box.width > 0 else { return }
        let photo = fitted, have = max(image.size.width, image.size.height) * image.scale
        guard max(photo.width, photo.height) * displayScale * scale >= have * 0.9, Date().timeIntervalSince(missed) > 5 else { return }
        reading = true
        Task {
            defer { reading = false; waited() }
            while scale > 1.01 {
                if source == nil {
                    fetching = media.id
                    if let url = await ImageLoader.shared.originalFile(media.id) { source = await SharpSource.open(url) }
                }
                guard let source else { missed = Date(); waited(); return }
                guard max(source.width, source.height) > have, let view = SharpMath.inView(box: box, photo: photo, zoom: scale, pan: offset) else { return }
                let part = SharpMath.withMargin(view)
                let sample = SharpMath.sample(source.width / (photo.width * displayScale * scale), filePixels: part.width * source.width * part.height * source.height)
                if let sharp, sharp.sample <= sample, SharpMath.covers(sharp.part, view) { return }
                guard let piece = await source.piece(part, sample: sample) else { return }
                if scale > 1.01 { sharp = piece }
                waited()
            }
        }
    }

    private func waited() { if fetching == media.id { fetching = nil } }

    private func told(_ zoomed: Bool) {
        if zoomed { if zoomedId != media.id { zoomedId = media.id } } else if zoomedId == media.id { zoomedId = nil }
    }

    /// As far as its pixels go, by what the server said of it until the file is in. A drawn photo of the demo has none.
    private var deepest: CGFloat {
        media.scene != nil ? SharpMath.zoom : SharpMath.limit(known: source?.width ?? CGFloat(media.width ?? 0), photoWidth: fitted.width * displayScale)
    }

    private var fitted: CGSize { SharpMath.fitted(image.map { $0.size.width / max($0.size.height, 1) } ?? media.ratio, in: box) }

    /// Keeps a zoomed photo from being dragged away from its edges.
    private func clamped(_ o: CGSize) -> CGSize { SharpMath.clamp(o, box: box, photo: fitted, zoom: scale) }

    private func reset() {
        scale = 1; base = 1; offset = .zero; lastOffset = .zero; told(false); sharp = nil; waited()
        // A pinch the system broke off says no end of its own.
        pinch = nil; dragZero = .zero
    }
}

