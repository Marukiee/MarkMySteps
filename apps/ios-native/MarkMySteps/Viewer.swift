import AVFoundation
import SwiftUI
import UIKit

/// A small ring beside the photo's options while the sharp photo is still coming in for what you zoomed in on, the same as
/// Android's and of the same glass as the buttons. It fills with what is in, and waits a moment before it shows: a file that is nearly there needs none.
private struct FetchRing: View {
    let id: String?
    /// On screen: the top bar makes room for it.
    @Binding var shown: Bool
    @State private var last = ""
    @State private var filled = 0.0

    var body: some View {
        // In and being read: full, not gone.
        let part = OriginalsProgress.shared.parts["\(id ?? last)/original"] ?? 1
        ZStack {
            if shown {
                ZStack {
                    Circle().stroke(.primary.opacity(0.3), lineWidth: 2.5)
                    if part < 0 { Turning() } else { Circle().trim(from: 0, to: filled).stroke(.primary, style: StrokeStyle(lineWidth: 2.5, lineCap: .round)).rotationEffect(.degrees(-90)) }
                }
                .frame(width: 18, height: 18)
                .frame(width: 34, height: 34)
                .glassEffect(.regular, in: .circle)
                .accessibilityElement()
                .accessibilityLabel("Scherpe foto laden")
                .transition(.scale(scale: 0.7).combined(with: .opacity))
            }
        }
        // In the row of the buttons: the edge, close, options, and the space between them; on their middle line.
        .padding(.top, 13)
        .padding(.trailing, 156)
        .allowsHitTesting(false)
        .onChange(of: part, initial: true) { withAnimation(.linear(duration: id == nil ? 0.12 : 0.22)) { filled = max(0, part) } }
        .task(id: id) {
            if let id {
                last = id
                guard !shown, (try? await Task.sleep(for: .milliseconds(350))) != nil else { return }
                filled = max(0, OriginalsProgress.shared.parts["\(id)/original"] ?? 1)
                withAnimation(.easeOut(duration: 0.24)) { shown = true }
            } else if shown {
                // Closed first, then gone.
                guard (try? await Task.sleep(for: .milliseconds(140))) != nil else { return }
                withAnimation(.easeIn(duration: 0.26)) { shown = false }
            }
        }
    }

    /// The server did not say how large the file is.
    private struct Turning: View {
        @State private var round = false
        var body: some View {
            Circle().trim(from: 0, to: 0.28).stroke(.primary, style: StrokeStyle(lineWidth: 2.5, lineCap: .round))
                .rotationEffect(.degrees(round ? 360 : 0))
                .onAppear { withAnimation(.linear(duration: 0.9).repeatForever(autoreverses: false)) { round = true } }
        }
    }
}

/// Two fingers are for the photo, also while the page still rolls on from a swipe: the pager would take the first of the two
/// for itself and turn the page. From the second finger on it lets go, until all of them are up. Never recognises anything.
final class TwoFingers: UIGestureRecognizer {
    private var down: Set<UITouch> = []
    private var scroll: UIScrollView? { view as? UIScrollView }

    static func watch(_ scroll: UIScrollView) {
        guard !(scroll.gestureRecognizers ?? []).contains(where: { $0 is TwoFingers }) else { return }
        let two = TwoFingers()
        two.cancelsTouchesInView = false
        two.delaysTouchesEnded = false
        scroll.addGestureRecognizer(two)
    }

    override func canPrevent(_ other: UIGestureRecognizer) -> Bool { false }
    override func canBePrevented(by other: UIGestureRecognizer) -> Bool { false }

    override func touchesBegan(_ touches: Set<UITouch>, with event: UIEvent) {
        down.formUnion(touches)
        if down.count > 1 { scroll?.panGestureRecognizer.isEnabled = false }
    }
    override func touchesEnded(_ touches: Set<UITouch>, with event: UIEvent) { up(touches) }
    override func touchesCancelled(_ touches: Set<UITouch>, with event: UIEvent) { up(touches) }

    private func up(_ touches: Set<UITouch>) {
        down.subtract(touches)
        if down.isEmpty { state = .failed }
    }

    override func reset() {
        super.reset()
        down = []
        guard let scroll, !scroll.panGestureRecognizer.isEnabled, scroll.isScrollEnabled else { return }
        scroll.panGestureRecognizer.isEnabled = true
        // Let go of between two photos, with nothing zoomed in: on to the nearest.
        let width = scroll.bounds.width, x = scroll.contentOffset.x
        guard width > 0, !scroll.isDecelerating, abs(x - (x / width).rounded() * width) > 0.5 else { return }
        scroll.setContentOffset(CGPoint(x: (x / width).rounded() * width, y: scroll.contentOffset.y), animated: true)
    }
}

/// Photos full screen, the whole trip to swipe through, growing out of their tile and back into it (the system
/// zoom transition, swipe down to close). Pinch or double-tap to zoom; originals keep HDR. On top the day with the
/// place it was taken under it, the ⋯ menu (covers, download, open in or share, Immich) and close. Below, for a
/// film, its controls, then how people reacted and what they said.
struct PhotoViewer: View {
    let item: ViewerItem
    /// The photo on show, told once paging comes to rest (not on every frame of a swipe, which made the page behind
    /// the viewer work along and the swipe hitch).
    @Binding var current: String
    /// Where the pager stands, in photos (2.5 is halfway between the third and the fourth), every frame.
    @State private var pos: CGFloat
    @State private var pager: ScrollPosition
    /// While the gallery strip leads, the pager follows it instead of the other way round.
    @State private var scrubbing = false
    /// The buttons over the photo; a tap on the photo shows or hides them at once.
    @State private var chrome = true
    @State private var pageWidth: CGFloat = 402
    @State private var reactions = Remote.Reactions()
    @State private var comments: [Remote.Comment] = []
    @State private var picking = false
    @State private var showComments = false
    /// The photo that is zoomed in; the pager stands still for as long as there is one.
    @State private var zoomedId: String?
    private var zoomed: Bool { zoomedId != nil }
    /// The photo whose sharp file is waited for while zoomed in.
    @State private var fetching: String?
    @State private var ring = false
    @State private var pages = ScrollFinder.Holder()
    @State private var stops: [ViewerApi.StopRow]?
    @State private var immich: String?
    @State private var note: String?
    @State private var noteSticky = false
    @State private var sharing: SharedFile?
    @State private var video = VideoHandle()
    /// The story of a photo being written.
    @State private var captionAsk: CaptionAsk?
    @Environment(\.dismiss) private var dismiss
    @Environment(\.openURL) private var openURL

    /// Screenshots only (`-menuPreview YES`): a demo trip shows the menu and reactions as on your own server trip.
    /// Nothing can be sent: a demo trip has no server id, and every trip call stops on that.
    init(item: ViewerItem, current: Binding<String>) {
        self.item = item
        _current = current
        let start = item.photos.firstIndex { $0.id == item.start.id } ?? 0
        _pos = State(initialValue: CGFloat(start))
        _pager = State(initialValue: ScrollPosition(id: item.start.id))
    }

    private var live: Bool { item.trip.remoteId != nil || Launch.menuPreview }
    /// The photo nearest to where the pager stands, for what the bars say while it moves.
    private var index: Int { min(max(Int(pos.rounded()), 0), max(item.photos.count - 1, 0)) }
    private var media: Media? { item.photos.indices.contains(index) ? item.photos[index] : nil }
    /// The photo on show for the bars, the same as `media`; reactions and comments go to this one.
    private var shownId: String { media?.id ?? current }
    private var store: Store { Store.shared }
    private var knowsPlaces: Bool { item.photos.contains { $0.lat != nil && $0.lon != nil } }

    var body: some View {
        // A pager of its own (not a TabView), so the strip below can follow every frame of a swipe exactly.
        ScrollView(.horizontal) {
            LazyHStack(spacing: 0) {
                ForEach(item.photos) { media in
                    Group {
                        if media.video {
                            VideoPage(media: media, active: current == media.id, handle: video, onTap: tapped)
                        } else {
                            ZoomablePhoto(media: media, active: current == media.id, zoomedId: $zoomedId, fetching: $fetching, onTap: { chrome.toggle() }, onTouch: folded)
                        }
                    }
                    .containerRelativeFrame([.horizontal, .vertical])
                    .id(media.id)
                }
            }
            .scrollTargetLayout()
            // One finger turns the page, two never do: they are for the photo.
            .background { ScrollFinder(holder: pages) { $0.panGestureRecognizer.maximumNumberOfTouches = 1; TwoFingers.watch($0) }.frame(width: 0, height: 0) }
        }
        .scrollTargetBehavior(.paging)
        .scrollPosition($pager)
        .scrollIndicators(.hidden)
        .scrollDisabled(zoomed)
        .scrollClipDisabled()
        .onScrollGeometryChange(for: CGFloat.self) { geo in
            (geo.contentOffset.x + geo.contentInsets.leading) / max(geo.containerSize.width, 1)
        } action: { _, x in
            if !scrubbing { pos = x }
        }
        .onScrollGeometryChange(for: CGFloat.self) { $0.containerSize.width } action: { _, w in pageWidth = w }
        .onScrollPhaseChange { _, phase in
            // Come to rest: that photo is the one on show.
            if phase == .idle && !scrubbing { settle(index) }
        }
        .background(.black)
        .ignoresSafeArea()
        .overlay(alignment: .top) { if chrome { topBar.transition(.opacity) } }
        .overlay(alignment: .bottom) { if chrome && !zoomed { bottomBar.transition(.opacity) } }
        .overlay(alignment: .top) { noteView }
        // The small panel above the keyboard for the story under a photo, as the comments' sheet holds its own.
        .overlay { PanelHost(wanted: captionAsk, close: { captionAsk = nil }) { ask in CaptionPanel(ask: ask) { captionAsk = nil } } }
        // The buttons come in at a calm pace and go a little quicker, as on Android.
        .animation(chrome ? .easeOut(duration: 0.22) : .easeIn(duration: 0.15), value: chrome)
        .animation(.calm, value: zoomed)
        .sheet(isPresented: $showComments) {
            CommentsSheet(trip: item.trip, mediaId: current, comments: $comments)
                .preferredColorScheme(.dark)
        }
        .sheet(item: $sharing) { file in ActivityView(items: [file.url]).ignoresSafeArea().presentationDetents([.medium, .large]) }
        .environment(\.colorScheme, .dark)
        .statusBarHidden(zoomed || !chrome)
        // Zoomed in, pinching back or moving down is about the photo; it never closes the viewer.
        .interactiveDismissDisabled(zoomed)
        .onChange(of: current) { picking = false }
        // The first finger had already moved the page a little when the second came down, or a swipe was still on its way:
        // to the photo that is under the fingers.
        .onChange(of: zoomedId) {
            guard let zoomedId, let i = item.photos.firstIndex(where: { $0.id == zoomedId }), abs(pos - CGFloat(i)) > 0.001 || current != zoomedId else { return }
            settle(i)
            withAnimation(.smooth(duration: 0.25)) { pager.scrollTo(id: zoomedId) }
        }
        .overlay(alignment: .topTrailing) { FetchRing(id: fetching, shown: $ring) }
        .task(id: current) {
            // The photos either side are fetched ahead, so paging never waits.
            guard let i = item.photos.firstIndex(where: { $0.id == current }) else { return }
            for j in [i + 1, i - 1] where item.photos.indices.contains(j) && item.photos[j].scene == nil {
                _ = await ImageLoader.shared.load(item.photos[j].id, "preview")
            }
            // Then their originals, once the photo on show has its own: the next one is in HDR at once too.
            guard !Task.isCancelled, item.photos[i].scene == nil else { return }
            if !item.photos[i].video { guard await ImageLoader.shared.originalFile(item.photos[i].id) != nil else { return } }
            for j in [i + 1, i - 1] where item.photos.indices.contains(j) && item.photos[j].scene == nil && !item.photos[j].video {
                guard !Task.isCancelled else { return }
                _ = await ImageLoader.shared.originalFile(item.photos[j].id)
            }
        }
        .task {
            guard live else { return }
            async let r = Remote.reactions(item.trip)
            async let c = Remote.comments(item.trip)
            async let s = ViewerApi.stops(item.trip)
            // Your own Immich is no use on a followed trip.
            async let i: String? = item.trip.isFollowed ? nil : ViewerApi.immichUrl()
            reactions = (try? await r) ?? Remote.Reactions()
            comments = (try? await c) ?? []
            stops = (try? await s) ?? []
            immich = await i
        }
    }

    /// A tap on a film: folds the reactions away when they are open, else shows or hides the buttons. A photo does the
    /// second once no other tap has followed (two of them zoom).
    private func tapped() {
        if !folded() { chrome.toggle() }
    }

    private func folded() -> Bool {
        guard picking else { return false }
        withAnimation(.snappy) { picking = false }
        return true
    }

    /// The pager came to rest on photo `i`, by a swipe or by the strip.
    private func settle(_ i: Int) {
        guard item.photos.indices.contains(i) else { return }
        pos = CGFloat(i)
        if current != item.photos[i].id { current = item.photos[i].id }
    }

    // MARK: Top

    private var topBar: some View {
        HStack(alignment: .top, spacing: 10) {
            if let media {
                let i = index
                VStack(alignment: .leading, spacing: 1) {
                    HStack(alignment: .firstTextBaseline, spacing: 8) {
                        Text(Format.dayHeading(media.takenAt)).font(.outfit(15, 600)).lineLimit(1)
                        // Clearly readable on the dark glass: a soft white, not the system's grey.
                        // Makes way for the ring, which would leave the day no room on a narrow phone.
                        if !ring {
                            Text("\(i + 1)/\(item.photos.count)").font(.inter(12.5, 600)).foregroundStyle(.white.opacity(0.78))
                                .monospacedDigit()
                                .contentTransition(.numericText())
                                .transition(.opacity)
                        }
                    }
                    // Only on trips whose photos know where they were taken, so the line never sits empty everywhere.
                    if knowsPlaces { PlaceLine(media: media, photos: item.photos, index: i, stops: stops) }
                }
                .padding(.horizontal, 16)
                .frame(height: 52)
                .glassEffect(.regular, in: .capsule)
            }
            Spacer(minLength: 0)
            if ring { Color.clear.frame(width: 34, height: 1) }
            if live, let media {
                menu(media)
            }
            Button { dismiss() } label: {
                Image(systemName: "xmark").font(.system(size: 17, weight: .semibold)).frame(width: 30, height: 30)
            }
            .buttonStyle(.glass)
            .buttonBorderShape(.circle)
            .controlSize(.large)
            .tint(.primary)
            .accessibilityLabel("Sluiten")
        }
        .padding(.horizontal, 16)
        .animation(.calm, value: index)
        .animation(.smooth(duration: 0.25), value: ring)
    }

    /// The same options as the web's viewer: the trip's or a stop's cover (owner only), the original saved to Foto's,
    /// opened in or shared with another app, and your own photo in Immich.
    private func menu(_ media: Media) -> some View {
        let owner = (item.trip.ownerId != nil && item.trip.ownerId == store.me?.id) || Launch.menuPreview
        let stop = stops.flatMap { ViewerApi.stopFor(media, $0) }
        let what = media.video ? "Video" : "Foto"
        let mine = media.userId != nil && media.userId == store.me?.id
        return Menu {
            if owner {
                Section {
                    Button("Cover van de reis", systemImage: "photo") {
                        cover("Cover van de reis") { try await ViewerApi.setTripCover(item.trip, mediaId: media.id) }
                    }
                    if let stop {
                        Button("Cover van \(stop.name)", systemImage: "mappin.and.ellipse") {
                            cover("Cover van \(stop.name)") { try await ViewerApi.setStopCover(item.trip, stopId: stop.id, mediaId: media.id) }
                        }
                    }
                }
            }
            Section {
                Button("\(what) downloaden", systemImage: "arrow.down.to.line") { download(media) }
                Button("Openen in of delen", systemImage: "square.and.arrow.up") { share(media) }
            }
            // Only your own photos live in your Immich; a friend's are on theirs.
            if let immich, mine, let asset = media.immichAssetId, let url = URL(string: "\(immich)/photos/\(asset)") {
                Section {
                    Button("Openen in Immich", systemImage: "arrow.up.forward.app") { openURL(url) }
                }
            }
        } label: {
            Image(systemName: "ellipsis").font(.system(size: 17, weight: .semibold)).frame(width: 30, height: 30)
        }
        .buttonStyle(.glass)
        .buttonBorderShape(.circle)
        .controlSize(.large)
        .tint(.primary)
        .accessibilityLabel("Opties")
    }

    private func cover(_ label: String, _ work: @escaping () async throws -> Void) {
        Task {
            do {
                try await work()
                show("\(label) ingesteld")
                Haptic.tap()
                await store.load()
            } catch {
                show("Instellen lukte niet")
            }
        }
    }

    private func download(_ media: Media) {
        show("Downloaden…", sticky: true)
        Task {
            switch await ViewerApi.saveToPhotos(media) {
            case .saved: show("Opgeslagen in Foto's"); Haptic.tap()
            case .denied: show("Geef MarkMySteps toegang tot Foto's in Instellingen")
            case .failed: show("Downloaden lukte niet")
            }
        }
    }

    private func share(_ media: Media) {
        show("\(media.video ? "Video" : "Foto") ophalen…", sticky: true)
        Task {
            do {
                let file = try await ViewerApi.original(media)
                show(nil)
                sharing = SharedFile(url: file)
            } catch {
                show("Ophalen lukte niet")
            }
        }
    }

    private func show(_ text: String?, sticky: Bool = false) {
        withAnimation(.calm) { note = text; noteSticky = sticky }
        guard let text, !sticky else { return }
        Task {
            try? await Task.sleep(for: .seconds(2.4))
            if note == text { withAnimation(.calm) { note = nil } }
        }
    }

    @ViewBuilder private var noteView: some View {
        if let note {
            HStack(spacing: 10) {
                if noteSticky { ProgressView().controlSize(.small) }
                Text(note).font(.inter(15, 550))
            }
            .padding(.horizontal, 18)
            .frame(height: 44)
            .glassEffect(.regular, in: .capsule)
            .padding(.top, 70)
            // As on Android: it grows a little and fades in where it stands, instead of travelling down from the edge.
            .transition(.scale(scale: 0.85).combined(with: .opacity))
        }
    }

    // MARK: Bottom

    private var bottomBar: some View {
        let id = shownId
        let mine = reactions.mine[id]
        let counts = reactions.counts[id] ?? [:]
        let said = comments.filter { $0.mediaId == id }.count
        let story = media.flatMap { Captions.shared.text($0) }
        return VStack(alignment: .leading, spacing: 12) {
            // The story first, above the film's controls and the strip.
            if let story {
                CaptionBlock(text: story, maxOpen: UIScreen.main.bounds.height * 0.4)
                    .id(media?.id)
                    .transition(.opacity)
            }
            if media?.video == true {
                VideoControls(handle: video)
                    .transition(.opacity)
            }
            // Every photo in a strip, as a gallery app has it; it glides up and down with the reactions above the heart.
            if item.photos.count > 1 {
                Filmstrip(photos: item.photos, pos: pos, scrubbing: $scrubbing, onScrub: { p in
                    pos = p
                    pager.scrollTo(x: p * pageWidth)
                }, onSettle: { i in
                    pager.scrollTo(id: item.photos[i].id)
                    settle(i)
                }, onTap: { i in
                    Haptic.tap()
                    withAnimation(.smooth(duration: 0.3)) { pager.scrollTo(id: item.photos[i].id) }
                })
                .padding(.horizontal, -16)
            }
            ReactionBar(
                mine: mine, counts: counts, names: reactions.names[id] ?? [], comments: said, enabled: live,
                picking: $picking, onReact: react, onComments: { showComments = true },
                onCaption: canWriteCaption ? { openCaption() } : nil, hasCaption: story != nil
            )
            .opacity(live ? 1 : 0.5)
        }
        .frame(maxWidth: .infinity, alignment: .leading)
        .padding(.horizontal, 16)
        .padding(.bottom, 12)
        // Dark enough behind white words on a light photo too (at least 4.5 to 1): about 60 percent black from the story's
        // first line down, fading in above it; only when there is a story.
        .background(alignment: .bottom) {
            VStack(spacing: 0) {
                LinearGradient(colors: [.clear, .black.opacity(0.62)], startPoint: .top, endPoint: .bottom).frame(height: 48)
                Color.black.opacity(0.62).ignoresSafeArea(edges: .bottom)
            }
            .padding(.top, -48)
            .opacity(story == nil ? 0 : 1)
            .allowsHitTesting(false)
        }
        .animation(.calm, value: media?.video)
        .animation(.calm, value: story == nil)
    }

    /// Who may write the day stories may write a photo's too, on a photo that is on the server and a server that
    /// knows stories under photos.
    private var canWriteCaption: Bool {
        guard let media, item.trip.remoteId != nil, media.captionKnown else { return false }
        return item.trip.mayWriteStories(me: store.me?.id)
    }

    private func openCaption() {
        guard let media, canWriteCaption else { return }
        Haptic.tap()
        picking = false
        captionAsk = CaptionAsk(trip: item.trip, mediaId: media.id, video: media.video, current: Captions.shared.text(media)) { kept in
            Captions.shared.set(media.id, kept)
        }
    }

    /// Your reaction, shown at once and then sent; put back if the server refuses.
    private func react(_ kind: String?) {
        guard live else { return }
        let id = shownId
        let before = reactions
        let old = reactions.mine[id]
        var counts = reactions.counts[id] ?? [:]
        if let old { counts[old] = max(0, (counts[old] ?? 1) - 1) }
        if let kind { counts[kind, default: 0] += 1 }
        reactions.counts[id] = counts.filter { $0.value > 0 }
        reactions.mine[id] = kind
        Task {
            do { try await Remote.setReaction(item.trip, mediaId: id, kind: kind) } catch { reactions = before }
        }
    }
}

/// The story under a photo, white on the dark of the viewer: three lines when closed, with dots when there is more; a tap
/// opens it (the height glides) up to `maxOpen`, then it scrolls, and another tap closes it. Only tappable when there is
/// more to read. Its line breaks stay.
private struct CaptionBlock: View {
    let text: String
    let maxOpen: CGFloat
    @State private var open = false
    @State private var full: CGFloat = 0
    @State private var closed: CGFloat = 0

    private var more: Bool { full > closed + 1 }

    @State private var width: CGFloat = 0

    /// What the closed story shows and over how many lines. Three lines, with dots when it goes on; but never ending on an
    /// empty line (a blank third line shows two) and, cut at the end of a paragraph, ending on its last word and the dots
    /// ("ook zo…", not "ook zo.…"). Cut in the middle of a paragraph the system's own dots at the end of line three do.
    private var closedText: (text: String, lines: Int) {
        guard width > 0 else { return (text, 3) }
        let storage = NSTextStorage(string: text, attributes: [.font: Fonts.ui("Inter", 16, 450)])
        let layout = NSLayoutManager()
        let container = NSTextContainer(size: CGSize(width: width, height: .greatestFiniteMagnitude))
        container.lineFragmentPadding = 0
        layout.addTextContainer(container)
        storage.addLayoutManager(layout)
        var lines: [NSRange] = []
        layout.enumerateLineFragments(forGlyphRange: layout.glyphRange(for: container)) { _, _, _, glyphs, stop in
            lines.append(layout.characterRange(forGlyphRange: glyphs, actualGlyphRange: nil))
            if lines.count == 4 { stop.pointee = true }
        }
        let ns = text as NSString
        guard lines.count > 3 else { return (text, 3) }
        func cut(_ upTo: NSRange) -> String {
            var s = ns.substring(to: NSMaxRange(upTo)).trimmingCharacters(in: .whitespacesAndNewlines)
            while let last = s.last, ".,;:!?…".contains(last) { s.removeLast() }
            return s + "…"
        }
        let third = ns.substring(with: lines[2])
        if third.trimmingCharacters(in: .whitespacesAndNewlines).isEmpty { return (cut(lines[1]), 2) }
        if third.hasSuffix("\n") { return (cut(lines[2]), 3) }
        return (text, 3)
    }

    private func label(_ limit: Int?) -> some View {
        let closed = closedText
        return Text(limit == nil ? text : closed.text).font(.inter(16, 450)).lineSpacing(3.6).lineLimit(limit == nil ? nil : closed.lines).foregroundStyle(.white)
            .frame(maxWidth: .infinity, alignment: .leading)
            .fixedSize(horizontal: false, vertical: true)
    }

    var body: some View {
        let height = open && more ? min(full, maxOpen) : closed
        ScrollView(.vertical) {
            label(open ? nil : 3)
        }
        .scrollDisabled(!(open && more))
        .scrollIndicators(.hidden)
        .frame(height: closed == 0 ? nil : height, alignment: .top)
        .background {
            // The two heights, measured on copies nobody sees.
            label(nil).hidden().onGeometryChange(for: CGFloat.self) { $0.size.height } action: { full = $0 }
            label(3).hidden().onGeometryChange(for: CGFloat.self) { $0.size.height } action: { closed = $0 }
        }
        .onGeometryChange(for: CGFloat.self) { $0.size.width } action: { width = $0 }
        .contentShape(.rect)
        .onTapGesture {
            guard more else { return }
            withAnimation(.smooth(duration: 0.3)) { open.toggle() }
        }
        .accessibilityElement(children: .ignore)
        .accessibilityLabel(text)
        .accessibilityHint(more ? (open ? "Tik om in te klappen" : "Tik om alles te lezen") : "")
        .accessibilityAddTraits(more ? .isButton : [])
    }
}

/// The photos as a strip of small tiles under the photo, as a phone's gallery has it (Android's Filmstrip). The strip
/// and the photo are one movement: swiping the photo slides the strip along exactly, and sliding the strip slides the
/// photo along with a light tick for each photo it passes; it always comes to rest on a tile, and a tap goes to that
/// photo. Every tile keeps the same slot (36 pt and 8 pt of air); the one in the middle only grows on screen while its
/// neighbours step aside as far, so the gaps stay equal and nothing in the strip ever shifts or jumps.
private struct Filmstrip: View {
    let photos: [Media]
    /// Where the pager stands, in photos.
    let pos: CGFloat
    @Binding var scrubbing: Bool
    let onScrub: (CGFloat) -> Void
    let onSettle: (Int) -> Void
    let onTap: (Int) -> Void
    @State private var scroll = ScrollPosition()
    /// Where the strip stands, in photos, while it leads.
    @State private var stripPos: CGFloat = 0
    @State private var lastTick = -1
    @State private var width: CGFloat = 402

    init(photos: [Media], pos: CGFloat, scrubbing: Binding<Bool>, onScrub: @escaping (CGFloat) -> Void,
         onSettle: @escaping (Int) -> Void, onTap: @escaping (Int) -> Void) {
        self.photos = photos
        self.pos = pos
        _scrubbing = scrubbing
        self.onScrub = onScrub
        self.onSettle = onSettle
        self.onTap = onTap
        // Opened deep in a long trip: the strip starts on that photo from its first frame.
        _scroll = State(initialValue: ScrollPosition(x: pos * Filmstrip.slot))
    }

    private static let tile: CGFloat = 36
    private static let slot: CGFloat = 44
    private static let grow: CGFloat = 0.26

    var body: some View {
        let side = max(0, (width - Filmstrip.slot) / 2)
        ScrollView(.horizontal) {
            LazyHStack(spacing: 0) {
                ForEach(Array(photos.enumerated()), id: \.element.id) { i, m in
                    Button { onTap(i) } label: {
                        MediaView(media: m)
                            .frame(width: Filmstrip.tile, height: 48)
                            .background(.white.opacity(0.12))
                            .clipShape(.rect(cornerRadius: 7))
                            .scaleEffect(scale(i))
                            .offset(x: shift(i))
                            .frame(width: Filmstrip.slot, height: 64)
                            .contentShape(.rect)
                    }
                    .buttonStyle(.plain)
                    .accessibilityLabel("Foto \(i + 1) van \(photos.count)")
                }
            }
            .scrollTargetLayout()
            // Room before the first tile and after the last, so every tile can stand in the middle; with it, tile i
            // stands in the middle at exactly i slots, whatever the width. Padding, not a spacer in the row: the lazy
            // row then only holds equal tiles and knows its length exactly, also far from where it is drawn.
            .padding(.horizontal, side)
        }
        .scrollTargetBehavior(SlotSnap(slot: Filmstrip.slot, count: photos.count))
        .scrollPosition($scroll)
        .scrollIndicators(.hidden)
        .frame(height: 64)
        .onGeometryChange(for: CGFloat.self) { $0.size.width } action: { width = $0 }
        .onScrollGeometryChange(for: CGFloat.self) { geo in
            geo.contentOffset.x / Filmstrip.slot
        } action: { _, p in
            guard scrubbing else { return }
            let clamped = min(max(p, 0), CGFloat(photos.count - 1))
            stripPos = clamped
            // The photo stands where the strip is, with a tick for each photo passed.
            let near = Int(clamped.rounded())
            if lastTick >= 0 && near != lastTick { UISelectionFeedbackGenerator().selectionChanged() }
            lastTick = near
            onScrub(clamped)
        }
        .onScrollPhaseChange { _, phase in
            switch phase {
            case .interacting, .tracking:
                if !scrubbing { stripPos = pos; lastTick = Int(pos.rounded()); scrubbing = true }
            case .idle:
                // Let go: the strip has come to rest on a tile, and that is the photo.
                guard scrubbing else { return }
                let target = min(max(Int(stripPos.rounded()), 0), photos.count - 1)
                scrubbing = false
                lastTick = -1
                onSettle(target)
                place(CGFloat(target))
            default: break
            }
        }
        // The photo leads: the strip stands exactly where the pager is, every frame.
        .onChange(of: pos) { _, p in if !scrubbing { place(p) } }
        .onChange(of: width) { place(pos) }
        .onAppear {
            place(pos)
            // Once more after the first layout, by the photo itself, so a strip opened deep in a long trip stands on it.
            DispatchQueue.main.async {
                guard !scrubbing, photos.indices.contains(Int(pos.rounded())) else { return }
                scroll.scrollTo(id: photos[Int(pos.rounded())].id, anchor: .center)
            }
        }
    }

    /// Tile `p` in the middle.
    private func place(_ p: CGFloat) { scroll.scrollTo(x: p * Filmstrip.slot) }

    /// Where to draw the emphasis: where the photo is, or the strip while it leads.
    private var focus: CGFloat { scrubbing ? stripPos : pos }

    /// How much tile `i` is the one in the middle: 1 right there, 0 one photo away.
    private func emphasis(_ i: Int) -> CGFloat { min(1, max(0, 1 - abs(CGFloat(i) - focus))) }

    private func scale(_ i: Int) -> CGFloat { 1 + Filmstrip.grow * emphasis(i) }

    /// The neighbours step aside by half of what the tiles nearest the middle grew.
    private func shift(_ i: Int) -> CGFloat {
        let a = Int(focus.rounded(.down)), b = a + 1
        var shift: CGFloat = 0
        for j in [a, b] where j != i {
            shift += Filmstrip.tile * Filmstrip.grow * emphasis(j) / 2 * (i > j ? 1 : -1)
        }
        return shift
    }
}

/// Lets go of the strip only ever on a tile: the nearest slot to where the flick would have ended.
private struct SlotSnap: ScrollTargetBehavior {
    let slot: CGFloat
    let count: Int
    func updateTarget(_ target: inout ScrollTarget, context: TargetContext) {
        let i = min(max((target.rect.origin.x / slot).rounded(), 0), CGFloat(max(count - 1, 0)))
        target.rect.origin.x = i * slot
    }
}

/// A file handed to the share sheet.
struct SharedFile: Identifiable {
    let url: URL
    var id: String { url.absoluteString }
}

/// The system share sheet: open in another app, save, AirDrop, send.
struct ActivityView: UIViewControllerRepresentable {
    let items: [Any]
    func makeUIViewController(context: Context) -> UIActivityViewController { UIActivityViewController(activityItems: items, applicationActivities: nil) }
    func updateUIViewController(_ controller: UIActivityViewController, context: Context) {}
}

/// Where the photo was taken, under the date, as the web does it: the place its spot lies in, else the stop near
/// that spot. The line keeps its height and its last name while the next one is looked up, and only crossfades when
/// the name really changes, so twenty photos in one town never flash it twenty times.
private struct PlaceLine: View {
    let media: Media
    let photos: [Media]
    let index: Int
    let stops: [ViewerApi.StopRow]?
    @State private var place: String?

    var body: some View {
        ZStack(alignment: .leading) {
            if let place {
                Text(place).id(place).transition(.opacity)
            }
        }
        .font(.inter(12.5, 500))
        // A soft white like the counter: the system's secondary grey measured 3.15:1 on the dark glass.
        .foregroundStyle(.white.opacity(0.78))
        .lineLimit(1)
        .frame(height: 16, alignment: .leading)
        .animation(.easeInOut(duration: 0.25), value: place)
        .task(id: "\(media.id)/\(stops != nil)") {
            let fallback = stops.flatMap { ViewerApi.stopFor(media, $0)?.name }
            // As the web: a photo that does not know where it was taken has no place; the stop only stands in when
            // the spot has no name.
            guard let lat = media.lat, let lon = media.lon else { place = nil; return }
            if case let .some(known) = ViewerApi.knownPlace(lat: lat, lon: lon) {
                place = known ?? fallback
            } else if let name = try? await ViewerApi.placeName(lat: lat, lon: lon) {
                place = name
            } else {
                place = fallback ?? place
            }
            // The neighbours' names ahead of time, so paging shows them straight away.
            for n in [index + 1, index - 1] where photos.indices.contains(n) {
                if let la = photos[n].lat, let lo = photos[n].lon { _ = try? await ViewerApi.placeName(lat: la, lon: lo) }
            }
        }
    }
}

// MARK: Reactions

/// A summary of who reacted that opens into a list: the first two names, how many more, and a row per named person
/// (a globe after a name a visitor typed) with the unnamed ones counted as visitors. No emoji per name (Mark).
private struct WhoLiked: View {
    let names: [Remote.ReactionName]
    let total: Int
    @State private var open = false

    private static let red = Color(hex: 0xFF5A5F)

    private var summary: String {
        let shown = names.prefix(2).map(\.name).joined(separator: ", ")
        let more = total - min(names.count, 2)
        if shown.isEmpty { return total == 1 ? "1 bezoeker" : "\(total) bezoekers" }
        return more > 0 ? shown + " en \(more) \(more == 1 ? "ander" : "anderen")" : shown
    }

    var body: some View {
        let unnamed = total - names.count
        VStack(alignment: .leading, spacing: 6) {
            Button {
                Haptic.tap()
                withAnimation(.smooth(duration: 0.3)) { open.toggle() }
            } label: {
                HStack(spacing: 6) {
                    Image(systemName: "heart.fill").font(.system(size: 12, weight: .semibold)).foregroundStyle(Self.red)
                    Text(summary).font(.inter(13, 500)).foregroundStyle(.white.opacity(0.92)).lineLimit(1)
                    Image(systemName: "chevron.right").font(.system(size: 10, weight: .bold)).foregroundStyle(.white.opacity(0.6))
                        .rotationEffect(.degrees(open ? 90 : 0))
                }
                .padding(.leading, 6)
                .frame(minHeight: 28)
                .contentShape(.rect)
            }
            .buttonStyle(.plain)
            .accessibilityLabel("Wie vond dit leuk")
            if open {
                ScrollView {
                    VStack(alignment: .leading, spacing: 8) {
                        ForEach(Array(names.enumerated()), id: \.offset) { _, n in
                            HStack(spacing: 6) {
                                Image(systemName: "heart.fill").font(.system(size: 11)).foregroundStyle(Self.red)
                                Text(n.name).font(.inter(13, 500)).foregroundStyle(.white.opacity(0.92)).lineLimit(1)
                                if n.guest {
                                    Image(systemName: "globe").font(.system(size: 11)).foregroundStyle(.white.opacity(0.6))
                                        .accessibilityLabel("Bezoeker")
                                }
                            }
                        }
                        if unnamed > 0 {
                            Text(unnamed == 1 ? "1 bezoeker" : "\(unnamed) bezoekers")
                                .font(.inter(13, 500)).foregroundStyle(.white.opacity(0.55))
                        }
                    }
                    .padding(.leading, 6)
                    .frame(maxWidth: .infinity, alignment: .leading)
                }
                .frame(maxHeight: 200)
                .fixedSize(horizontal: false, vertical: true)
                .transition(.opacity.combined(with: .move(edge: .top)))
            }
        }
        .clipped()
    }
}

/// Your reaction with what people gave, and the comments. A tap opens the five reactions, as on the web; the one you
/// pick pops and lifts, and the button takes it over with a bounce. Your own pick again takes it back.
private struct ReactionBar: View {
    let mine: String?
    let counts: [String: Int]
    let names: [Remote.ReactionName]
    let comments: Int
    let enabled: Bool
    @Binding var picking: Bool
    let onReact: (String?) -> Void
    let onComments: () -> Void
    /// The pencil for the story under the photo; nil where you may not write one.
    var onCaption: (() -> Void)? = nil
    var hasCaption = false
    /// The one just picked, held while it lifts and the row folds away.
    @State private var picked: String?
    @State private var pop: CGFloat = 1

    /// The one exception to the calm springs: a little life in the reactions.
    private static let lively = Animation.spring(response: 0.34, dampingFraction: 0.58)

    var body: some View {
        let total = counts.values.reduce(0, +)
        VStack(alignment: .leading, spacing: 10) {
            // Who liked it, above the buttons, whether or not the five reactions are open.
            if total > 0 { WhoLiked(names: names, total: total) }
            if picking {
                VStack(alignment: .leading, spacing: 8) {
                    HStack(spacing: 2) {
                        ForEach(Array(Remote.reactionKinds.enumerated()), id: \.element) { i, kind in
                            ReactionChoice(
                                emoji: Remote.reactionEmoji[kind] ?? "", index: i,
                                on: (picked ?? mine) == kind, dimmed: picked != nil && picked != kind
                            ) { choose(kind) }
                        }
                    }
                    .padding(6)
                    .glassEffect(.regular, in: .capsule)
                }
                .transition(.scale(scale: 0.6, anchor: .bottomLeading).combined(with: .opacity))
            }
            HStack(spacing: 8) {
                Button {
                    Haptic.tap()
                    withAnimation(.snappy) { picking.toggle() }
                } label: {
                    HStack(spacing: 4) {
                        Group {
                            if let mine {
                                Text(Remote.reactionEmoji[mine] ?? "").font(.system(size: 20))
                            } else {
                                Image(systemName: "heart").font(.system(size: 19, weight: .semibold))
                            }
                        }
                        .frame(width: 24, height: 24)
                        .scaleEffect(pop)
                        // The others' picks as a small stack, then how many.
                        ForEach(counts.filter { $0.key != mine && $0.value > 0 }.sorted { $0.value > $1.value }.prefix(3).map(\.key), id: \.self) { kind in
                            Text(Remote.reactionEmoji[kind] ?? "").font(.system(size: 15)).transition(.scale.combined(with: .opacity))
                        }
                        if total > 0 {
                            Text("\(total)").font(.outfit(16, 650)).monospacedDigit().padding(.leading, 4).contentTransition(.numericText())
                        }
                    }
                    .padding(.horizontal, 16)
                    .frame(height: 48)
                    .contentShape(.capsule)
                }
                .buttonStyle(PressStyle(scale: 0.94))
                .glassEffect(mine != nil || picking ? .regular.tint(.white.opacity(0.16)).interactive() : .regular.interactive(), in: .capsule)
                .accessibilityLabel(mine == nil ? "Reageren" : "Jouw reactie wijzigen")

                Button { Haptic.tap(); onComments() } label: {
                    HStack(spacing: 8) {
                        Image(systemName: "bubble.left").font(.system(size: 18, weight: .semibold))
                        Text(comments == 0 ? "Reageer" : "\(comments)").font(.outfit(16, 650)).monospacedDigit()
                    }
                    .padding(.horizontal, 16)
                    .frame(height: 48)
                    .contentShape(.capsule)
                }
                .buttonStyle(PressStyle(scale: 0.94))
                .glassEffect(.regular.interactive(), in: .capsule)
                .accessibilityLabel("Opmerkingen")

                if let onCaption {
                    Spacer(minLength: 0)
                    Button(action: onCaption) {
                        Image(systemName: "pencil").font(.system(size: 18, weight: .semibold))
                            .frame(width: 48, height: 48)
                            .contentShape(.circle)
                    }
                    .buttonStyle(PressStyle(scale: 0.94))
                    .glassEffect(.regular.interactive(), in: .circle)
                    .accessibilityLabel(hasCaption ? "Verhaaltje aanpassen" : "Verhaaltje schrijven")
                    .transition(.opacity)
                }
            }
            .foregroundStyle(.white)
        }
        .disabled(!enabled)
        .animation(.snappy, value: counts)
        .onChange(of: picking) { _, on in if on { picked = nil } }
        .onChange(of: mine) {
            // The button's emoji pops in with a bounce each time your pick changes.
            pop = 0.4
            withAnimation(Self.lively) { pop = 1 }
        }
    }

    private func choose(_ kind: String) {
        UIImpactFeedbackGenerator(style: .medium).impactOccurred()
        let again = mine == kind
        withAnimation(Self.lively) { picked = again ? "" : kind }
        onReact(again ? nil : kind)
        Task {
            try? await Task.sleep(for: .milliseconds(340))
            withAnimation(.snappy) { picking = false }
        }
    }
}

/// One of the five: pops in after its left neighbour, shrinks under the finger, and lifts when it is yours.
private struct ReactionChoice: View {
    let emoji: String
    let index: Int
    let on: Bool
    let dimmed: Bool
    let action: () -> Void
    @State private var entered = false

    var body: some View {
        Button(action: action) {
            Text(emoji)
                .font(.system(size: 28))
                .frame(width: 48, height: 48)
                .background(Circle().fill(.white.opacity(on ? 0.22 : 0)))
                .scaleEffect(on ? 1.3 : 1)
                .offset(y: on ? -10 : 0)
        }
        .buttonStyle(PressStyle(scale: 0.82))
        .scaleEffect(entered ? 1 : 0.3)
        .opacity((entered ? 1 : 0) * (dimmed ? 0.45 : 1))
        .animation(.spring(response: 0.34, dampingFraction: 0.58), value: on)
        .animation(.easeOut(duration: 0.2), value: dimmed)
        .onAppear {
            withAnimation(.spring(response: 0.34, dampingFraction: 0.62).delay(Double(index) * 0.035)) { entered = true }
        }
        .accessibilityLabel(emoji)
        .accessibilityAddTraits(on ? .isSelected : [])
    }
}

// MARK: Comments

/// The comments on one photo, with a field to add your own; your own (or as organiser anyone's) can go again.
struct CommentsSheet: View {
    let trip: Trip
    let mediaId: String?
    var day: String? = nil
    @Binding var comments: [Remote.Comment]
    @State private var text = ""
    @State private var sending = false
    @State private var error: String?
    /// A guest on a followed trip gives a name once; it goes under every comment after.
    @State private var askName: NameAsk?

    struct NameAsk: Identifiable {
        let id = UUID()
        let name: String
    }
    @FocusState private var focused: Bool

    private var list: [Remote.Comment] {
        if let mediaId { return comments.filter { $0.mediaId == mediaId } }
        return comments.filter { $0.day == day && $0.mediaId == nil }
    }

    var body: some View {
        let list = list
        NavigationStack {
            ScrollViewReader { proxy in
                List {
                    if list.isEmpty {
                        Text("Nog niemand heeft gereageerd. Wees de eerste.").foregroundStyle(.secondary)
                    }
                    ForEach(list) { c in
                        HStack(alignment: .top, spacing: 12) {
                            Text(String(c.author.prefix(1)).uppercased())
                                .font(.outfit(15, 700))
                                .foregroundStyle(Brand.accent)
                                .frame(width: 36, height: 36)
                                .background(Brand.accent.opacity(0.16), in: .circle)
                            VStack(alignment: .leading, spacing: 3) {
                                HStack(spacing: 6) {
                                    Text(c.author).font(.outfit(15, 600)).lineLimit(1)
                                    Text(c.at.formatted(.relative(presentation: .named).locale(Format.dutch))).font(.inter(12, 450)).foregroundStyle(.secondary).fixedSize()
                                }
                                Text(c.body).font(.inter(15.5, 450))
                            }
                        }
                        .id(c.id)
                        .swipeActions(edge: .trailing) {
                            if c.canDelete {
                                Button(role: .destructive) { remove(c) } label: { Label("Verwijderen", systemImage: "trash") }
                            }
                        }
                        .contextMenu {
                            if c.canDelete {
                                Button("Verwijderen", systemImage: "trash", role: .destructive) { remove(c) }
                            }
                        }
                    }
                    if let error { Text(error).foregroundStyle(Brand.danger) }
                }
                .onChange(of: list.count) { if let last = list.last { withAnimation { proxy.scrollTo(last.id, anchor: .bottom) } } }
            }
            .safeAreaInset(edge: .bottom) {
                HStack(spacing: 10) {
                    TextField("Schrijf een reactie", text: $text, axis: .vertical)
                        .font(.inter(17))
                        .lineLimit(1...4)
                        .focused($focused)
                        .padding(.horizontal, 14)
                        .padding(.vertical, 10)
                        .background(Color.primary.opacity(0.08), in: .rect(cornerRadius: 20))
                    Button { send() } label: {
                        ZStack {
                            Image(systemName: "arrow.up").font(.system(size: 16, weight: .bold)).opacity(sending ? 0 : 1)
                            ProgressView().controlSize(.small).opacity(sending ? 1 : 0)
                        }
                        .frame(width: 22, height: 22)
                    }
                    .buttonStyle(.borderedProminent)
                    .buttonBorderShape(.circle)
                    .disabled(text.trimmingCharacters(in: .whitespacesAndNewlines).isEmpty || sending)
                    .accessibilityLabel("Versturen")
                }
                .padding(.horizontal, 16)
                .padding(.vertical, 10)
                // Gone while a name is asked for: the button showed round the panel's corner.
                .opacity(askName == nil ? 1 : 0)
                .animation(.calm, value: askName == nil)
                .background(.bar)
            }
            .navigationTitle("Reacties")
            .navigationBarTitleDisplayMode(.inline)
            .animation(.calm, value: list.map(\.id))
        }
        .overlay {
            PanelHost(wanted: askName, close: { askName = nil }) { ask in
                GuestNamePanel(name: ask.name, onClose: { askName = nil }) { name in
                    askName = nil
                    FollowStore.shared.guestName = name
                    send()
                }
            }
        }
        .presentationDetents([.medium, .large])
    }

    private func send() {
        let body = String(text.trimmingCharacters(in: .whitespacesAndNewlines).prefix(1000))
        guard !body.isEmpty, !sending else { return }
        if trip.isFollowed && FollowStore.shared.guestName == nil {
            askName = NameAsk(name: Store.shared.me?.name ?? "")
            return
        }
        sending = true
        error = nil
        Task {
            do {
                let made: Remote.Comment?
                if let mediaId { made = try await Remote.addComment(trip, mediaId: mediaId, body: body) }
                else if let day { made = try await Remote.addDayComment(trip, day: day, body: body) }
                else { made = nil }
                // The server's own comment when it sends one back; otherwise shown as written.
                let name = trip.isFollowed ? (FollowStore.shared.guestName ?? "") : (Store.shared.me?.name ?? "")
                comments.append(made ?? Remote.Comment(id: UUID().uuidString, mediaId: mediaId, day: day, author: name.isEmpty ? "Jij" : name, body: body, at: Date(), canDelete: !trip.isFollowed))
                text = ""
                Haptic.tap()
            } catch {
                self.error = (error as? Api.Failure)?.message ?? "Versturen lukte niet"
            }
            sending = false
        }
    }

    private func remove(_ c: Remote.Comment) {
        let before = comments
        withAnimation(.calm) { comments.removeAll { $0.id == c.id } }
        Task {
            do { try await Remote.deleteComment(trip, c.id) } catch {
                comments = before
                self.error = (error as? Api.Failure)?.message ?? "Verwijderen lukte niet"
            }
        }
    }
}

// MARK: Video

/// The film on show: its player, where it is, and the play, pause and sound the controls set.
@Observable
final class VideoHandle {
    private(set) var player: AVPlayer?
    var playing = true
    var muted = false
    var position: Double = 0
    var duration: Double = 0
    var scrubbing = false
    var ready: Bool { player != nil && duration > 0 }
    private var observer: Any?

    func attach(_ p: AVPlayer) {
        guard player !== p else { return }
        detach()
        player = p
        p.isMuted = muted
        position = p.currentTime().seconds.isFinite ? p.currentTime().seconds : 0
        observer = p.addPeriodicTimeObserver(forInterval: CMTime(value: 1, timescale: 20), queue: .main) { [weak self, weak p] time in
            guard let self, let p else { return }
            if !self.scrubbing { self.position = time.seconds.isFinite ? time.seconds : 0 }
            if let d = p.currentItem?.duration.seconds, d.isFinite, d > 0, d != self.duration { self.duration = d }
        }
        playing = true
        p.play()
    }

    func detach() {
        if let observer, let player { player.removeTimeObserver(observer) }
        observer = nil
        player?.pause()
        player = nil
        position = 0
        duration = 0
    }

    func toggle() {
        guard let player else { return }
        playing.toggle()
        if playing { player.play() } else { player.pause() }
    }

    func mute() {
        muted.toggle()
        player?.isMuted = muted
    }

    func seek(_ seconds: Double) {
        position = seconds
        player?.seek(to: CMTime(seconds: seconds, preferredTimescale: 600), toleranceBefore: .zero, toleranceAfter: .zero)
    }
}

/// A film in the viewer: its still first, then playing (round and round) while it is the page in view.
private struct VideoPage: View {
    let media: Media
    let active: Bool
    let handle: VideoHandle
    var onTap: () -> Void = {}
    @State private var player: AVPlayer?
    @State private var ready = false
    @State private var loop: NSObjectProtocol?

    var body: some View {
        ZStack {
            RemotePhoto(id: media.id, size: "preview")
                .aspectRatio(media.ratio, contentMode: .fit)
                .opacity(ready ? 0 : 1)
            if let player {
                PlayerLayerView(player: player) { ready = true }
                    .aspectRatio(media.ratio, contentMode: .fit)
                    .opacity(ready ? 1 : 0)
            }
        }
        .frame(maxWidth: .infinity, maxHeight: .infinity)
        .contentShape(.rect)
        // As a photo: a tap shows or hides the buttons; the film plays and pauses with its own button.
        .onTapGesture { onTap() }
        .animation(.easeOut(duration: 0.25), value: ready)
        .task(id: media.id) {
            guard player == nil, let url = try? await Remote.videoURL(media.id) else { return }
            let p = AVPlayer(playerItem: AVPlayerItem(url: url))
            p.actionAtItemEnd = .pause
            // At the end it starts again, as a short clip on the phone does.
            loop = NotificationCenter.default.addObserver(forName: AVPlayerItem.didPlayToEndTimeNotification, object: p.currentItem, queue: .main) { [weak p] _ in
                p?.seek(to: .zero)
                p?.play()
            }
            player = p
            if active { handle.attach(p) }
        }
        .onChange(of: active) { _, on in
            guard let player else { return }
            if on { handle.attach(player) } else {
                player.pause()
                player.seek(to: .zero)
            }
        }
        .onDisappear {
            player?.pause()
            if let player, handle.player === player { handle.detach() }
            if let loop { NotificationCenter.default.removeObserver(loop) }
        }
    }
}

/// A film's controls: play and pause, how far (drag to scrub), how long, and the sound.
private struct VideoControls: View {
    let handle: VideoHandle
    @State private var resume = false

    var body: some View {
        HStack(spacing: 10) {
            Button { Haptic.tap(); handle.toggle() } label: {
                Image(systemName: handle.playing ? "pause.fill" : "play.fill")
                    .font(.system(size: 18, weight: .semibold))
                    .contentTransition(.symbolEffect(.replace))
                    .frame(width: 44, height: 44)
            }
            .buttonStyle(.plain)
            .glassEffect(.regular.interactive(), in: .circle)
            .accessibilityLabel(handle.playing ? "Pauzeren" : "Afspelen")

            Text(clock(handle.position)).font(.inter(13, 600)).monospacedDigit()
            Slider(value: Binding(get: { min(handle.position, max(handle.duration, 0.01)) }, set: { handle.seek($0) }),
                   in: 0...max(handle.duration, 0.01)) { editing in
                handle.scrubbing = editing
                if editing {
                    resume = handle.playing
                    if handle.playing { handle.toggle() }
                } else if resume {
                    handle.toggle()
                }
            }
            .tint(.white)
            .disabled(!handle.ready)
            .accessibilityLabel("Positie in de video")
            Text(clock(handle.duration)).font(.inter(13, 600)).monospacedDigit().foregroundStyle(.white.opacity(0.78))

            Button { Haptic.tap(); handle.mute() } label: {
                Image(systemName: handle.muted ? "speaker.slash.fill" : "speaker.wave.2.fill")
                    .font(.system(size: 16, weight: .semibold))
                    .contentTransition(.symbolEffect(.replace))
                    .frame(width: 44, height: 44)
            }
            .buttonStyle(.plain)
            .glassEffect(.regular.interactive(), in: .circle)
            .accessibilityLabel(handle.muted ? "Geluid aan" : "Geluid uit")
        }
        .foregroundStyle(.white)
    }

    private func clock(_ seconds: Double) -> String {
        let s = max(0, Int(seconds.isFinite ? seconds : 0))
        return s >= 3600 ? String(format: "%d:%02d:%02d", s / 3600, s / 60 % 60, s % 60) : String(format: "%d:%02d", s / 60, s % 60)
    }
}

/// AVPlayerLayer in SwiftUI, telling when the first frame is ready to show.
private struct PlayerLayerView: UIViewRepresentable {
    let player: AVPlayer
    let onReady: @MainActor @Sendable () -> Void

    final class LayerView: UIView {
        override static var layerClass: AnyClass { AVPlayerLayer.self }
        var playerLayer: AVPlayerLayer { layer as! AVPlayerLayer }
        var observation: NSKeyValueObservation?
    }

    func makeUIView(context: Context) -> LayerView {
        let view = LayerView()
        view.playerLayer.player = player
        view.playerLayer.videoGravity = .resizeAspect
        let ready = onReady
        view.observation = view.playerLayer.observe(\.isReadyForDisplay, options: [.new]) { layer, _ in
            if layer.isReadyForDisplay { Task { @MainActor in ready() } }
        }
        return view
    }

    func updateUIView(_ view: LayerView, context: Context) {}
}
