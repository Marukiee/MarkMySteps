import MapKit
import SwiftUI

/// A trip, opened: the map, the name and facts, then Tijdlijn or Routeplanner.
/// The whole page is one List, so the planner's swipe and reorder are the system's own.
struct TripView: View {
    let base: Trip
    @Environment(Store.self) private var store
    @Environment(\.dismiss) private var dismiss
    @State private var trip: Trip
    @State private var media: [Media]?
    @State private var notes: [Remote.Note] = []
    @State private var comments: [Remote.Comment] = []
    @State private var storyEditor: StoryEditor?
    @State private var deletingNote: Remote.Note?
    @State private var tab: TripTab
    @State private var plan: PlanState
    @State private var showMap = Launch.map
    @State private var showPeople = Launch.page == "people"
    @State private var showMapStyle = Launch.page == "mapstyle"
    @State private var showSettings = Launch.page == "tripsettings"
    /// The km page, opened from the kilometres under the cover the way a trip opens from its card (ReachView).
    @State private var showReach = Launch.page == "reach"
    @State private var viewer: ViewerItem?
    /// The photo the viewer is on, so closing flies back into that one.
    @State private var viewerCurrent = ""
    @State private var titleShown = false
    /// The cover's lively colour: the page wears it (Mark), its figures, bar, buttons and chips in a tint of it.
    @State private var coverTone: Color?
    @State private var pageHeight: CGFloat = 800
    @State private var topInset: CGFloat = 62
    @State private var pastMap = false
    /// The up button steps aside while the keyboard is up, so it never covers a field's suggestions.
    @State private var keyboardUp = false
    /// The planner row waiting to stand under the top bar once the keyboard is up (see revealUnderBar).
    @State private var reveal: String?
    /// The add-a-stop field has the keyboard: the list gets room under its last card (see the end of the list).
    @State private var addRoom = false
    /// A followed trip whose link password has to be asked for again, or whose link has ended.
    @State private var askPassword = false
    @State private var linkGone = false
    @State private var saver = PlanSaver()
    /// Whether the stops have been read from the server, so the figures can wait in their place until then.
    @State private var stopsKnown: Bool
    /// The stops could not be read: the trip is not empty, so the page says so instead of showing none.
    @State private var stopsError: String?
    @State private var mapPosition: MapCameraPosition
    /// The day the map shows, nil for the whole trip; its own route once read from the server.
    @State private var mapDay: Date?
    @State private var dayRoute: [[LonLat]] = []
    @State private var serverDays: [(day: Date, points: Int, photos: Int)] = []
    @State private var mapSize: CGSize = .zero
    /// Whose photos the map shows (nil: everyone's), kept per trip; and the choice from before "Allemaal aan" or
    /// "uit", so a second tap on it goes back to that.
    @State private var photoUsers: Set<String>?
    @State private var photosBefore: Set<String>?
    /// The newest photo of the visit before this one, read before this one is written down, and the same for as long as
    /// the page is open.
    @State private var seenBefore: String?
    /// The page's own scroll view, for a jump that lands exactly.
    @State private var pageScroll = ScrollFinder.Holder()
    /// Room kept free on the map, as Android's padding: the bar with the buttons on top, the sheet's edge below, and
    /// half a photo pin with its count at the sides. More would leave the trip a small strip on this short map.
    private static let mapInsets = EdgeInsets(top: 124, leading: 48, bottom: 72, trailing: 48)
    @Namespace private var ns

    enum TripTab: Hashable { case timeline, planner }

    /// Room under the last row, so at the end of the page nothing lies under the round button to the top, nor in the
    /// planner under the pill to undo a removal (it lay on Nieuwe stop and on the Vlucht of the way back).
    private var endRoom: CGFloat { tab == .planner ? 124 : 76 }

    init(base: Trip) {
        self.base = base
        // What this trip showed last while the app runs, in the first frame already (loadMore reads the phone's own copy).
        let last = OpenedTrips.shared[base.id]
        _trip = State(initialValue: last.plan.map { base.planned($0) } ?? base)
        _media = State(initialValue: last.media)
        _notes = State(initialValue: last.notes ?? [])
        _tab = State(initialValue: Launch.page == "planner" ? .planner : .timeline)
        _plan = State(initialValue: PlanState(trip: base))
        _stopsKnown = State(initialValue: base.remoteId == nil)
        _mapPosition = State(initialValue: .rect(base.mapRect()))
        _photoUsers = State(initialValue: base.remoteId.flatMap { MapPhotosPref.get($0) })
        _seenBefore = State(initialValue: NewestSeen.get(base.id))
    }

    /// The map's height: as on Android a bit under half the screen, and low enough that the Tijdlijn and
    /// Routeplanner tabs stand clear above the floating tab bar when the trip opens.
    private var mapHeight: CGFloat { max(330, min(pageHeight * 0.46, pageHeight - 500)) }

    /// While the page grows out of its card, iOS counts the room of the top bar in the first row's height, and it does
    /// not measure again when nothing on the page changes: the second time you opened a trip its map hung too low,
    /// with a gap above the cover. So a first row taller than the map is measured once more.
    private func remeasureMap(_ scroll: UIScrollView) {
        let first = scroll.subviews.filter { $0 is UICollectionViewCell }.min { $0.frame.minY < $1.frame.minY }
        guard let first, first.frame.minY < 1, first.frame.height > mapHeight + 1 else { return }
        first.invalidateIntrinsicContentSize()
    }

    /// The pair this page hands down: a light tint of the cover with a deep ink of the same hue.
    private var pair: ButtonPair { Vibe.pair(Vibe.toneOf(coverTone, fallback: trip.color)) }

    var body: some View {
        ScrollViewReader { proxy in
            let days = Timeline.days(trip, media, notes: notes)
            List {
                mapHeader
                    .background { ScrollFinder(holder: pageScroll, found: remeasureMap).frame(width: 0, height: 0) }
                    .id("top")
                    .listRowInsets(EdgeInsets())
                    .listRowSeparator(.hidden)
                    .listRowBackground(Color.clear)

                // The cover at the top, the figures joined underneath in its tone.
                CoverTone(trip: trip) { tone in
                    VStack(spacing: 4) {
                        CoverCard(trip: trip, onPeople: { showPeople = true }, tappable: !trip.isFollowed)
                        FactsRow(trip: trip, photos: media?.count, tone: tone, stopsKnown: stopsKnown, ns: ns, onKm: { showReach = true })
                    }
                }
                .plainRow(top: 0)

                // While the trip is under way and there are photos since your last visit: straight to the newest ones.
                // The timeline itself keeps running from the first day to the last, as the story it is.
                if trip.underWay, let newest = Timeline.newestDayToJump(days, seen: seenBefore) {
                    NewestPhotosButton(photos: days.flatMap(\.photos)) {
                        Haptic.tap()
                        guard tab != .timeline else { return go(to: newest, in: days, proxy: proxy) }
                        // From the planner: the timeline first, and on once its rows are there.
                        withAnimation(.calm) { tab = .timeline }
                        DispatchQueue.main.asyncAfter(deadline: .now() + 0.4) { go(to: newest, in: days, proxy: proxy) }
                    }
                    // As much room above it as the tabs under it have (Mark).
                    .plainRow(top: 18)
                    .transition(.opacity)
                }

                Picker("Weergave", selection: $tab.animation(.calm)) {
                    Text("Tijdlijn").tag(TripTab.timeline)
                    Text("Routeplanner").tag(TripTab.planner)
                }
                .pickerStyle(.segmented)
                .controlSize(.large)
                .plainRow(top: 18, bottom: 16)
                .id("tabs")

                if let stopsError {
                    RetryBar(text: stopsError) {
                        withAnimation(.calm) { self.stopsError = nil }
                        Task { await loadMore(again: true) }
                    }
                    .plainRow(bottom: 14)
                    .transition(.opacity)
                }

                switch tab {
                case .timeline:
                    TimelineRows(trip: trip, media: media, days: days, ns: ns, hidden: nil, unread: stopsError != nil, onPhoto: { item in
                        viewerCurrent = item.start.id
                        viewer = item
                    }, onPlace: { date in
                        Haptic.tap()
                        go(to: date, in: days, proxy: proxy)
                    }, stories: stories)
                case .planner:
                    // Only on the stops as the server has them: on an empty plan you could start planning a full trip
                    // over again (Mark's hunt, offline).
                    if stopsKnown {
                        PlannerRows(trip: trip, plan: $plan, onFocusAdd: {
                            addRoom = true
                            revealUnderBar("add", proxy: proxy)
                        }, onBlurAdd: { addRoom = false }, saver: saver, onReveal: { id in
                            revealUnderBar(id, proxy: proxy)
                        }, onRoom: { addRoom = $0 }, media: media)
                    } else if stopsError == nil {
                        ProgressView().frame(maxWidth: .infinity).plainRow(top: 24, bottom: 24)
                    }
                }

                // While you type in the last card, room under it: it can stand under the bar, and fewer places do not
                // shorten the list and pull it down under your thumb.
                Color.clear.frame(height: addRoom && tab == .planner ? max(endRoom, pageHeight * 0.5) : endRoom).plainRow()
            }
            .listStyle(.plain)
            .listRowSpacing(0)
            .scrollContentBackground(.hidden)
            .environment(\.defaultMinListRowHeight, 0)
            .background(Brand.paper)
            // No soft blur of the system's scroll edge: over the map it drew a pale band behind the buttons, and
            // under it the day headings ran through the title. A solid bar comes in instead (below).
            .scrollEdgeEffectHidden(true, for: .top)
            .onGeometryChange(for: CGFloat.self) { $0.safeAreaInsets.top } action: { if $0 > 0 { topInset = $0 } }
            .ignoresSafeArea(.container, edges: .top)
            .onGeometryChange(for: CGFloat.self) { $0.size.height } action: { pageHeight = $0 }
            // While the viewer pages, the timeline behind it keeps that photo in view.
            .onChange(of: viewerCurrent) {
                guard let v = viewer, v.source == nil, let m = days.flatMap(\.photos).first(where: { $0.id == viewerCurrent }),
                      let row = Timeline.rowId(m, in: days) else { return }
                proxy.scrollTo(row, anchor: .center)
            }
            // The bar turns solid, and the name comes into it, once the page's sheet reaches the bar; while the map
            // is under it there is no background at all.
            .onScrollGeometryChange(for: Bool.self) { geo in
                geo.contentOffset.y + geo.contentInsets.top > mapHeight - 30 - (topInset + 58)
            } action: { _, shown in
                withAnimation(.easeOut(duration: 0.2)) { titleShown = shown }
            }
            .overlay(alignment: .top) {
                // The bar behind the buttons: the page colour, closed at the bottom with a hairline, so nothing
                // runs through the title.
                // A wash of the cover's tint, as on Android: the bar belongs to the trip.
                pair.tint.mix(with: Brand.paper, by: 0.45)
                    .frame(height: topInset + 58)
                    .overlay(alignment: .bottom) { pair.ink.opacity(0.12).frame(height: 0.5) }
                    .ignoresSafeArea(.container, edges: .top)
                    .opacity(titleShown ? 1 : 0)
                    .allowsHitTesting(false)
            }
            .onScrollGeometryChange(for: Bool.self) { geo in
                geo.contentOffset.y + geo.contentInsets.top > mapHeight + 80
            } action: { _, past in
                withAnimation(.calm) { pastMap = past }
            }
            .overlay(alignment: .bottomTrailing) {
                // Back to the top once the map has scrolled away. Not while a place is being searched: it lay on the
                // plus of a place (Mark's hunt).
                if pastMap && plan.pending == nil && !keyboardUp && !addRoom {
                    Button { withAnimation(.smooth) { proxy.scrollTo("top", anchor: .top) } } label: {
                        Image(systemName: "chevron.up").font(.system(size: 17, weight: .semibold)).frame(width: 30, height: 30)
                    }
                    .buttonStyle(.glass)
                    .buttonBorderShape(.circle)
                    .controlSize(.large)
                    .tint(.primary)
                    .padding(.trailing, 16)
                    .padding(.bottom, 8)
                    .transition(.scale(scale: 0.85).combined(with: .opacity).combined(with: .offset(y: 10)))
                    .accessibilityLabel("Naar boven")
                }
            }
            .overlay(alignment: .bottom) {
                // A removed stop can come back for 7 seconds.
                if let pending = plan.pending {
                    HStack(spacing: 12) {
                        Text("\(pending.name) verwijderd").font(.inter(15, 550)).foregroundStyle(Brand.ink).lineLimit(1)
                        Button("Ongedaan maken") { saver.undo($plan) }
                            .font(.inter(15, 650))
                            .foregroundStyle(Brand.accent)
                    }
                    .padding(.horizontal, 18)
                    .padding(.vertical, 12)
                    .background(Brand.paper, in: .capsule)
                    .overlay { Capsule().strokeBorder(Brand.line, lineWidth: 1) }
                    .contentShape(.capsule)
                    // The whole pill answers, so a slightly missed tap still brings the stop back.
                    .onTapGesture { saver.undo($plan) }
                    // Low on the screen, clear of the tab bar's own touch area; with the keyboard up the overlay already
                    // ends at the keyboard, so it sits just above it and not 64 points up the list.
                    .padding(.bottom, keyboardUp ? 12 : 64)
                    .transition(.move(edge: .bottom).combined(with: .opacity))
                }
            }
            .onReceive(NotificationCenter.default.publisher(for: UIResponder.keyboardDidShowNotification)) { _ in
                settleReveal(proxy: proxy)
            }
            .onAppear {
                saver.onSettled = { Task { await rereadStops() } }
                if let anchor = Launch.scroll, Launch.page == "trip" || Launch.page == "planner" {
                    DispatchQueue.main.asyncAfter(deadline: .now() + 0.6) { proxy.scrollTo(anchor, anchor: UnitPoint(x: 0.5, y: 0.13)) }
                }
            }
        }
        .environment(\.buttonPair, pair)
        .animation(.easeInOut(duration: 0.4), value: coverTone)
        .task(id: trip.coverId) {
            guard let id = trip.coverId else { coverTone = nil; return }
            coverTone = await ImageLoader.shared.tone(id)
        }
        .navigationTitle(trip.title)
        .navigationBarTitleDisplayMode(.inline)
        .navigationDestination(isPresented: $showReach) {
            ReachView(trip: trip).navigationTransition(.zoom(sourceID: "reach", in: ns))
        }
        // The km page worked out ahead, once this page has settled, so it opens with its map already drawn.
        .task(id: trip.km) {
            guard (trip.km ?? 0) > 0 else { return }
            try? await Task.sleep(for: .seconds(1.2))
            guard !Task.isCancelled else { return }
            await ReachView.prepare(trip)
        }
        .toolbar {
            // The name comes into the bar only once the map has scrolled away.
            ToolbarItem(placement: .principal) {
                Text(trip.title)
                    .font(.outfit(17, 620))
                    .foregroundStyle(pair.ink)
                    .lineLimit(1)
                    .opacity(titleShown ? 1 : 0)
                    .offset(y: titleShown ? 0 : 8)
            }
            // The trip's own buttons as on the web and Android: people, the map's style, the trip's settings, as one
            // connected glass group. The one whose panel is open is lit in the accent until the panel closes.
            ToolbarItem(placement: .topBarTrailing) {
                HStack(spacing: 2) {
                    if trip.isFollowed {
                        // Looking along: the map's style and the link, no people, no settings.
                        topButton("map", "Kaartstijl", open: showMapStyle) { showMapStyle = true }
                        followMenu
                    } else {
                        topButton("person.2", "Mensen en delen", open: showPeople) { showPeople = true }
                        topButton("map", "Kaartstijl", open: showMapStyle) { showMapStyle = true }
                        topButton("slider.horizontal.3", "Reisinstellingen", open: showSettings) { showSettings = true }
                    }
                }
                .animation(.calm, value: [showPeople, showMapStyle, showSettings])
            }
        }
        .sheet(item: $plan.flight) { target in
            FlightSheet(target: target) { number, from, to, via in
                saver.saveFlight(trip, $plan, target, send: PlannerRows.saves(trip, me: store.me?.id), number: number, from: from, to: to, via: via)
            }
        }
        .sheet(item: $storyEditor) { editor in StorySheet(editor: editor) { text in await saveStory(editor, text) } }
        .alert("Je verhaal van deze dag verwijderen?", isPresented: Binding(get: { deletingNote != nil }, set: { if !$0 { deletingNote = nil } }), presenting: deletingNote) { note in
            Button("Annuleren", role: .cancel) {}
            Button("Verwijderen", role: .destructive) {
                let before = notes
                withAnimation(.calm) { notes.removeAll { $0.id == note.id } }
                Task { do { try await Remote.deleteNote(trip, note.id) } catch { notes = before } }
            }
        } message: { _ in Text("Dit kan niet ongedaan worden gemaakt.") }
        .sheet(isPresented: $showPeople) { PeopleSheet(trip: trip) }
        // The link got another password while the trip is open: asked for at once, or when the photo or the big map over it
        // closes. The page used to go on with empty photos and say nothing.
        .onChange(of: viewer == nil && !showMap && base.followKey.map(FollowStore.shared.needsPassword.contains) == true) { _, ask in
            if ask { askPassword = true }
        }
        .onChange(of: askPassword) { _, ask in
            guard ask else { return }
            askPassword = false
            // Once, not over what you were typing.
            if let key = base.followKey, Panels.shared.followPassword?.key != key {
                Panels.shared.followPassword = FollowPasswordAsk(key: key, title: trip.title) { Task { await loadMore() } }
            }
        }
        .alert("Deze link werkt niet meer", isPresented: $linkGone) {
            Button("Oké", role: .cancel) {}
        }
        .sheet(isPresented: $showMapStyle) { MapStyleSheet(layers: photoLayers) }
        .navigationDestination(isPresented: $showSettings) {
            TripSettingsPage(trip: store.trips.first { $0.id == trip.id }.map { fresh in
                var t = fresh
                t.stops = trip.stops
                return t
            } ?? trip, onPeople: {
                showSettings = false
                DispatchQueue.main.asyncAfter(deadline: .now() + 0.45) { showPeople = true }
            }, onGone: {
                showSettings = false
                DispatchQueue.main.asyncAfter(deadline: .now() + 0.45) { dismiss() }
            })
        }
        .fullScreenCover(isPresented: $showMap) {
            // The big map opens its pins' photos itself, so closing the viewer comes back onto the big map.
            FullMapView(trip: trip, photos: shownPhotos, focus: focus, days: mapDays, day: $mapDay, tint: Vibe.toneOf(coverTone, fallback: trip.color))
                .navigationTransition(.zoom(sourceID: "map", in: ns))
        }
        .fullScreenCover(item: $viewer) { item in
            PhotoViewer(item: item, current: $viewerCurrent)
                // The whole presentation dark, so its glass and the system's own menus are dark too (in light mode
                // the menu turned brown glass and the place name grey on dark glass).
                .preferredColorScheme(.dark)
                .navigationTransition(.zoom(sourceID: item.source ?? viewerCurrent, in: ns))
        }
        .task(id: "\(base.id)/\(store.version)") { await loadMore() }
        .task(id: stopsError == nil) {
            // Something could not be read: asked again by itself, longer between two tries each time.
            var wait = 5
            while stopsError != nil {
                guard (try? await Task.sleep(for: .seconds(wait))) != nil else { return }
                wait = min(60, wait * 2)
                // Waiting for its password, or for good: asking by itself only put the same question up again, over what
                // you were typing.
                if let key = base.followKey, FollowStore.shared.needsPassword.contains(key) || FollowStore.shared.record(key)?.gone == true { continue }
                // Its own task: the page is done waiting (and this one stops) while that one still reads on.
                await Task { await loadMore(again: true) }.value
            }
        }
        .onChange(of: notes) { _, now in if base.remoteId != nil { OpenedTrips.shared[base.id].notes = now } }
        .onChange(of: media, initial: true) { _, now in if let now { NewestSeen.raise(base.id, now) } }
        .onChange(of: mapDay) { _, day in Task { await showDay(day) } }
        .onAppear {
            // Screenshots only (`-menuPreview YES`): a demo trip shows a day story as yours, to see how it looks.
            if Launch.menuPreview, base.remoteId == nil, notes.isEmpty, let first = trip.demoDays.first?.date {
                notes = [Remote.Note(id: "demo", day: PlannerRemote.isoDay(first), title: nil,
                                     body: "Vroeg op voor de zonsopkomst boven de kliffen. Daarna koffie in het dorp en de hele middag gewandeld langs de kust.",
                                     authorId: nil, author: "Mark")]
            }
        }
        .onReceive(NotificationCenter.default.publisher(for: UIResponder.keyboardWillShowNotification)) { _ in withAnimation(.calm) { keyboardUp = true } }
        .onReceive(NotificationCenter.default.publisher(for: UIResponder.keyboardWillHideNotification)) { _ in withAnimation(.calm) { keyboardUp = false } }
        .onAppear {
            if Launch.photo, viewer == nil, let first = trip.demoDays.first {
                let photos = Demo.media(trip, day: 0, date: first.date)
                DispatchQueue.main.asyncAfter(deadline: .now() + 0.6) { viewerCurrent = photos[0].id; viewer = ViewerItem(trip: trip, photos: photos, start: photos[0]) }
            }
        }
    }

    /// A search in the planner asks for its card to stand just under the top bar. It does so once, when the keyboard is
    /// up, so the field and the places under it have all the room down to the keyboard; never again as places come
    /// and go, which made the page jump and pushed a field under a tall list off the top.
    private func revealUnderBar(_ id: String, proxy: ScrollViewProxy) {
        reveal = id
        // Already up (the keyboard moves from one field to the next): no notification is coming.
        if keyboardUp { DispatchQueue.main.asyncAfter(deadline: .now() + 0.5) { settleReveal(proxy: proxy) } }
        // No keyboard at all (a hardware one): the request lapses, so a later keyboard never moves the page.
        DispatchQueue.main.asyncAfter(deadline: .now() + 2) { if reveal == id { reveal = nil } }
    }

    private func settleReveal(proxy: ScrollViewProxy) {
        guard let id = reveal else { return }
        reveal = nil
        jump(to: id, proxy: proxy)
    }

    /// To the first day in the timeline from `date` on (a place tile: the day its first photo was taken), its heading just
    /// under the solid bar.
    private func go(to date: Date, in days: [TimelineDay], proxy: ScrollViewProxy) {
        let target = Calendar.current.startOfDay(for: date)
        guard let i = days.firstIndex(where: { Calendar.current.startOfDay(for: $0.day.date) >= target }) else { return }
        jump(to: i == 0 ? "days" : "day\(i)", proxy: proxy)
    }

    /// Scrolls the page so the row `id` stands just under the solid bar, in one glide. A List only lines rows up at
    /// its top, middle or bottom (an anchor of 0.12 became the middle, so a place landed mid screen). Its own glide to
    /// the top is exact, also past rows that only take their real height on the way, and it keeps clear of the
    /// scroll view's inset: so for the length of the glide the page gets an inset as tall as the bar, and the day
    /// lands right under it.
    private func jump(to id: String, proxy: ScrollViewProxy) {
        let bar = topInset + 58 + 8
        guard let scroll = pageScroll.view else {
            withAnimation(.smooth(duration: 0.5)) { proxy.scrollTo(id, anchor: .top) }
            return
        }
        // The page's own inset is kept once, so a second tap during a glide never makes the extra room stay.
        let base = pageScroll.baseTop ?? scroll.contentInset.top
        pageScroll.baseTop = base
        pageScroll.jumps += 1
        let jump = pageScroll.jumps
        scroll.contentInset.top = base + bar
        withAnimation(.smooth(duration: 0.55)) { proxy.scrollTo(id, anchor: .top) }
        DispatchQueue.main.asyncAfter(deadline: .now() + 0.9) {
            guard pageScroll.jumps == jump else { return }
            // The inset goes again without moving anything: the content stays where it is.
            let offset = scroll.contentOffset
            scroll.contentInset.top = base
            scroll.contentOffset = offset
            pageScroll.baseTop = nil
        }
    }

    /// Your role on the trip; none on a followed one, whoever is on its member list.
    private var role: String? { trip.role(of: store.me?.id) }

    /// The ⋯ of a followed trip, as on its card: the link to share and letting it go.
    private var followMenu: some View {
        Menu {
            if let url = base.followKey.flatMap({ FollowStore.shared.record($0)?.url }).flatMap(URL.init(string:)) {
                ShareLink(item: url) { Label("Link delen", systemImage: "square.and.arrow.up") }
            }
            Button("Niet meer volgen", systemImage: "eye.slash") {
                guard let key = base.followKey else { return }
                dismiss()
                // After the page has left, so the card goes away in sight on the homepage.
                DispatchQueue.main.asyncAfter(deadline: .now() + 0.5) { withAnimation(.calm) { FollowStore.shared.remove(key) } }
            }
        } label: {
            Image(systemName: "ellipsis")
                .font(.system(size: 16, weight: .semibold))
                .foregroundStyle(Brand.ink)
                .frame(width: 40, height: 34)
                .contentShape(.capsule)
        }
        .tint(Brand.ink)
        .accessibilityLabel("Meer voor \(trip.title)")
    }

    private var stories: DayStories {
        DayStories(
            notes: notes, me: store.me?.id,
            canWrite: role == "OWNER" || role == "MEMBER" || Launch.menuPreview,
            onWrite: { day, note in storyEditor = StoryEditor(day: day, note: note) },
            onDelete: { note in deletingNote = note }
        )
    }

    /// Your story of a day, shown at once; the server's list replaces it when it sends one back.
    private func saveStory(_ editor: StoryEditor, _ text: String) async -> String? {
        let day = PlannerRemote.isoDay(editor.day)
        do {
            let fresh = try await Remote.saveNote(trip, day: day, body: text)
            withAnimation(.calm) {
                if let fresh { notes = fresh } else {
                    let name = store.me?.name ?? ""
                    let own = Remote.Note(id: editor.note?.id ?? UUID().uuidString, day: day, title: editor.note?.title, body: text.trimmingCharacters(in: .whitespacesAndNewlines),
                                          authorId: store.me?.id, author: name)
                    notes.removeAll { $0.id == own.id }
                    notes.append(own)
                }
            }
            Haptic.tap()
            return nil
        } catch {
            return (error as? Api.Failure)?.message ?? "Bewaren lukte niet"
        }
    }

    private func topButton(_ symbol: String, _ label: String, open: Bool, action: @escaping () -> Void) -> some View {
        Button {
            Haptic.tap()
            action()
        } label: {
            Image(systemName: symbol)
                .font(.system(size: 16, weight: .semibold))
                .foregroundStyle(open ? Color.white : Brand.ink)
                .frame(width: 40, height: 34)
                // One glass group in one colour, also once the bar stands (Mark): no tinted pill per button.
                .background { if open { Capsule().fill(Brand.accent) } }
                .contentShape(.capsule)
        }
        .buttonStyle(.plain)
        .accessibilityLabel(label)
        .accessibilityAddTraits(open ? .isSelected : [])
    }

    /// "Foto's op de kaart" in the map settings: only travellers who put photos on this map (a switch for someone
    /// with nothing on it does nothing).
    private var photoLayers: MapPhotoLayers? {
        guard let rid = trip.remoteId, let media else { return nil }
        let contributed = Set(media.compactMap(\.userId))
        let members = trip.members.filter { $0.userId.map(contributed.contains) ?? false }
        guard !members.isEmpty else { return nil }
        let on = photoUsers ?? Set(trip.members.compactMap(\.userId))
        func save(_ set: Set<String>?) {
            photoUsers = set
            MapPhotosPref.set(rid, set)
        }
        return MapPhotoLayers(members: members, me: store.me?.id, on: on, onToggle: { id in
            photosBefore = nil
            save(on.contains(id) ? on.subtracting([id]) : on.union([id]))
        }, onAll: { all, press in
            if press {
                if photosBefore == nil { photosBefore = on }
                save(all ? nil : [])
            } else if let before = photosBefore {
                save(before)
                photosBefore = nil
            }
        })
    }

    /// Your photos where they were taken, for the map: the real ones once read (those of the travellers picked in
    /// the map settings), in the demo the drawn ones at the day's stop.
    private var mapPhotos: [Media] {
        if let media {
            return media.filter { m in
                m.lat != nil && m.lon != nil && !m.video && (photoUsers.map { users in m.userId.map(users.contains) ?? true } ?? true)
            }
        }
        guard trip.remoteId == nil, !trip.upcoming else { return [] }
        return Timeline.days(trip, nil).flatMap { day -> [Media] in
            guard let at = day.day.stop?.at else { return [] }
            return day.photos.enumerated().map { k, m in
                var p = m
                // A little apart, as photos taken around a town are.
                p.lat = at.lat + Double((k * 7 + day.day.index * 3) % 9 - 4) * 0.012
                p.lon = at.lon + Double((k * 5 + day.day.index * 11) % 9 - 4) * 0.02
                return p
            }
        }
    }

    /// A pin on the map opens just its own photos, the one in front first, growing out of the pin and closing back
    /// into it.
    private func openFromMap(_ photos: [Media], _ front: Media) {
        viewerCurrent = front.id
        viewer = ViewerItem(trip: trip, photos: photos, start: front, source: "pin-\(front.id)")
    }

    /// The days the map can show on their own: those with photos on the map or, from the server, a recorded route.
    private var mapDays: [(day: Date, photos: Int)] {
        var counts: [Date: Int] = [:]
        for m in mapPhotos { counts[m.takenAt, default: 0] += 1 }
        for d in serverDays where d.points > 0 || d.photos > 0 { counts[d.day] = max(counts[d.day] ?? 0, d.photos) }
        return counts.keys.sorted().map { ($0, counts[$0] ?? 0) }
    }

    /// The photos on the map: all of them, or those of the day on show.
    private var shownPhotos: [Media] {
        guard let mapDay else { return mapPhotos }
        return mapPhotos.filter { $0.takenAt == mapDay }
    }

    private var focus: MapFocus? {
        mapDay.map { MapFocus(route: dayRoute, stops: Set(TripView.stops(trip, on: $0).map(\.name))) }
    }

    /// The stops whose stay covers a day (a stop without known dates: where the timeline puts that day).
    static func stops(_ trip: Trip, on day: Date) -> [Stop] {
        let cal = Format.calendar
        let covering = trip.stops.filter { s in
            guard let start = s.start, let end = cal.date(byAdding: .day, value: s.nights, to: start) else { return false }
            return start <= day && day <= end
        }
        return covering.isEmpty ? [Timeline.stopOn(trip, day)].compactMap { $0 } : covering
    }

    /// Picking a day frames that day's route and photos (or its stop); the whole trip again frames the whole trip.
    private func showDay(_ day: Date?) async {
        guard let day else {
            dayRoute = []
            withAnimation(.smooth(duration: 0.5)) { mapPosition = .rect(trip.fittedRect(size: mapSize, insets: TripView.mapInsets)) }
            return
        }
        let route = (try? await Remote.dayRoute(trip, day)) ?? []
        guard mapDay == day else { return }
        withAnimation(.calm) { dayRoute = route }
        let points = TripView.focusPoints(trip, day: day, route: route, photos: shownPhotos)
        withAnimation(.smooth(duration: 0.5)) { mapPosition = .rect(Trip.fitted(points, size: mapSize, insets: TripView.mapInsets, minMeters: 8000)) }
    }

    /// What a day on the map should fit: its route and photos, or else the stops of that day.
    static func focusPoints(_ trip: Trip, day: Date, route: [[LonLat]], photos: [Media]) -> [LonLat] {
        let shot = photos.compactMap { m -> LonLat? in
            guard let lat = m.lat, let lon = m.lon else { return nil }
            return LonLat(lon, lat)
        }
        let points = route.flatMap { $0 } + shot
        return points.isEmpty ? stops(trip, on: day).map(\.at) : points
    }

    private var mapHeader: some View {
        // The map moves under your finger without the page scrolling along, with your photos on it.
        TripMap(trip: trip, interactive: true, position: $mapPosition, photos: shownPhotos, focus: focus, ns: ns, tint: Vibe.toneOf(coverTone, fallback: trip.color), onGroup: openFromMap)
            .frame(height: mapHeight)
            // The camera frames the trip in the part of the map left free by the bar above and the sheet below.
            .onGeometryChange(for: CGSize.self) { $0.size } action: { size in
                guard size != mapSize else { return }
                mapSize = size
                mapPosition = .rect(trip.fittedRect(size: size, insets: TripView.mapInsets))
            }
            // The page's sheet laps over the map's lower edge, as on Android; Apple's logo and the legal
            // link sit under that edge, out of the way.
            .overlay(alignment: .bottom) {
                UnevenRoundedRectangle(topLeadingRadius: 30, topTrailingRadius: 30)
                    .fill(Brand.paper)
                    .frame(height: 30)
                    .overlay(alignment: .top) {
                        Capsule().fill(Brand.line).frame(width: 36, height: 4).padding(.top, 10)
                    }
            }
            .overlay(alignment: .bottomTrailing) {
                Button { showMap = true } label: {
                    Image(systemName: "arrow.up.left.and.arrow.down.right")
                        .font(.system(size: 15, weight: .semibold))
                        .foregroundStyle(Brand.ink)
                        .frame(width: 22, height: 22)
                }
                .buttonStyle(.glass)
                .buttonBorderShape(.circle)
                .controlSize(.large)
                .padding(.trailing, 14)
                .padding(.bottom, 42)
                .accessibilityLabel("Kaart vergroten")
            }
            .overlay(alignment: .bottomLeading) {
                // The day on the map, level with the expand button, as on Android; above it, while every
                // traveller's photos are switched off, a pill that says so and opens the map settings.
                VStack(alignment: .leading, spacing: 8) {
                    if photoUsers?.isEmpty == true {
                        Button {
                            Haptic.tap()
                            showMapStyle = true
                        } label: {
                            HStack(spacing: 6) {
                                Image(systemName: "camera").font(.system(size: 13, weight: .semibold))
                                Text("Foto's staan uit op de kaart").font(.outfit(14, 600)).lineLimit(1)
                            }
                            .foregroundStyle(Brand.ink)
                            .padding(.horizontal, 14)
                            .frame(height: 40)
                            .contentShape(.capsule)
                        }
                        .buttonStyle(.plain)
                        .glassEffect(.regular.interactive(), in: .capsule)
                        .transition(.scale(scale: 0.8, anchor: .bottomLeading).combined(with: .opacity))
                    }
                    if mapDays.count >= 2 {
                        MapDayPill(trip: trip, days: mapDays, day: $mapDay)
                    }
                }
                .animation(.calm, value: photoUsers?.isEmpty == true)
                .padding(.leading, 14)
                .padding(.bottom, 42)
            }
            .matchedTransitionSource(id: "map", in: ns)
    }

    /// The trip's stops read again after the planner's writes have landed, so the timeline, map and figures show the
    /// change. The planner keeps its own plan (unlike loadMore): what you did stays as you left it, and the camera
    /// stays where you put it. Only when no write is still running, or the read could come back before it landed.
    private func rereadStops() async {
        guard base.remoteId != nil, !trip.isFollowed, saver.running == 0 else { return }
        guard let (stops, outbound, back) = try? await Remote.stops(trip) else { return }
        // The trip itself too: a stop past the end makes the server stretch the dates, and the cover, the day
        // count and the nights in the planner follow them, as on Android.
        await store.refreshQuiet()
        // A write started while this was reading: its own landing reads again.
        guard saver.running == 0 else { return }
        var t = store.trips.first { $0.id == trip.id } ?? trip
        t.stops = stops
        t.outbound = outbound
        t.back = back
        trip = t
    }

    /// The trip as it was read last, from the phone, so it opens on that at once and also without a connection
    /// (TripKeep). Only to be seen: the planner still waits for the server's own stops, so nobody changes an old plan.
    private func showKept() {
        if !stopsKnown, trip.stops.isEmpty, let plan = Remote.keptStops(base) {
            trip = base.planned(plan)
            if mapDay == nil { withAnimation(.smooth(duration: 0.6)) { mapPosition = .rect(trip.fittedRect(size: mapSize, insets: TripView.mapInsets)) } }
        }
        if media == nil { media = Remote.keptMedia(base) }
        if notes.isEmpty, let kept = Remote.keptNotes(base) { notes = kept }
    }

    /// A trip from the server brings its stops and photos in only when it is opened. `again`: only what could not be
    /// read before, so a planner that is already in use keeps what you did.
    private func loadMore(again: Bool = false) async {
        guard base.remoteId != nil else { return }
        showKept()
        var origin = base
        if let key = base.followKey {
            // A followed trip: a good session first (its password may be asked again), then the trip as the link gives it.
            guard await readyToRead(key) else {
                // The link has ended or has another password now: its photos are not for this phone any more.
                TripKeep.forget(base.id)
                OpenedTrips.shared.forget(base.id)
                media = nil
                notes = []
                return
            }
            if let object = try? await FollowBackend.tripObject(key), let fresh = FollowStore.build(object, record: FollowStore.shared.record(key)) {
                origin = fresh
                trip = fresh.planned((trip.stops, trip.outbound, trip.back))
                if mapDay == nil { mapPosition = .rect(trip.fittedRect(size: mapSize, insets: TripView.mapInsets)) }
            }
        }
        // Side by side, and each for itself: the photos no longer wait for the stops, nor stay away when those fail.
        async let photos = Remote.media(base)
        var why: String?
        if !(again && stopsKnown) {
            do {
                let plan = try await Remote.stops(origin)
                let t = origin.planned(plan)
                let same = t.stops.map(\.at) == trip.stops.map(\.at)
                trip = t
                self.plan = PlanState(trip: t)
                // The camera glides to the stops at the pace of Android's 700 ms fly, not in a quick jump; it stays
                // where it is when they are the ones it already showed.
                if mapDay == nil, !same { withAnimation(.smooth(duration: 0.6)) { mapPosition = .rect(t.fittedRect(size: mapSize, insets: TripView.mapInsets)) } }
                withAnimation(.calm) { stopsKnown = true }
            } catch {
                // Not read is not empty: the figures keep waiting, the planner stays shut, and the page says why.
                // A read that was only cancelled (the page reloads) says nothing.
                guard !Task.isCancelled else { return }
                why = (error as? Api.Failure)?.message ?? "Kan de server niet bereiken"
                // The link's password changed since: asked again here, as when the trip opens.
                if let key = base.followKey, FollowStore.shared.needsPassword.contains(key) { askPassword = true }
            }
        }
        let loaded: [Media]
        do {
            loaded = try await photos
        } catch {
            guard !Task.isCancelled else { return }
            // Not read is not "no photos" either: what stood there stays.
            withAnimation(.calm) { stopsError = why ?? (error as? Api.Failure)?.message ?? "Kan de server niet bereiken" }
            return
        }
        withAnimation(.calm) { stopsError = why }
        // The days fade in where the waiting block was, instead of popping in at once.
        // What the server sends now is the truth again: a story kept from saving in the viewer is no longer needed.
        Captions.shared.forget(loaded.map(\.id))
        if loaded != media { withAnimation(.smooth(duration: 0.35)) { media = loaded } }
        // Opened: whatever is on the trip now counts as seen, so "n nieuw" starts again from here.
        if let key = base.followKey {
            let latest = try? await FollowBackend.latest(key)
            FollowStore.shared.markSeen(key, count: latest?.count ?? loaded.count, latestTakenAt: latest?.latestTakenAt)
        }
        // Which days have a route or photos, for the day pill on the map.
        serverDays = (try? await Remote.mapDays(base)) ?? []
        // The day stories and the comments on them, after the photos.
        async let n = Remote.notes(base)
        async let c = Remote.comments(base)
        notes = (try? await n) ?? notes
        comments = (try? await c) ?? comments
    }
}

extension TripView {
    /// Whether the followed trip can be read: a session that works, or the question for its password, or its end.
    fileprivate func readyToRead(_ key: String) async -> Bool {
        // A link that had ended is looked at once more before saying so.
        if FollowStore.shared.record(key)?.gone == true {
            await FollowStore.shared.refresh(key)
            if FollowStore.shared.record(key)?.gone == true { linkGone = true; return false }
        }
        do {
            _ = try await FollowStore.shared.token(key)
            return true
        } catch {
            if FollowStore.shared.needsPassword.contains(key) { askPassword = true }
            else if FollowStore.shared.record(key)?.gone == true { linkGone = true }
            // Anything else (no connection): what the card knows stays on screen, and the photos kept on the phone.
            return FollowStore.shared.record(key)?.gone == false && !FollowStore.shared.needsPassword.contains(key)
        }
    }
}

/// Finds the scroll view a view sits in, so the trip page can glide to an exact offset.
struct ScrollFinder: UIViewRepresentable {
    final class Holder {
        weak var view: UIScrollView?
        /// The scroll view's own top inset while a jump lends it extra room, and which jump is the latest.
        var baseTop: CGFloat?
        var jumps = 0
    }
    let holder: Holder
    /// What to set on the scroll view once it is found.
    var found: (UIScrollView) -> Void = { _ in }

    func makeUIView(context: Context) -> UIView {
        let v = UIView()
        v.isUserInteractionEnabled = false
        return v
    }

    func updateUIView(_ view: UIView, context: Context) {
        DispatchQueue.main.async {
            var next = view.superview
            while let s = next, !(s is UIScrollView) { next = s.superview }
            if let scroll = next as? UIScrollView { holder.view = scroll; found(scroll) }
        }
    }
}

extension View {
    /// A row of the trip page: on the page edge, no separator, no row background.
    func plainRow(top: CGFloat = 0, bottom: CGFloat = 0) -> some View {
        listRowInsets(EdgeInsets(top: top, leading: 16, bottom: bottom, trailing: 16))
            .listRowSeparator(.hidden)
            .listRowBackground(Color.clear)
    }
}

/// The trip's cover, as on the web: the photo, the name and the dates on it, the
/// people in the corner. Without a photo it is the trip's colour with the compass.
struct CoverCard: View {
    let trip: Trip
    var onPeople: () -> Void = {}
    /// A followed trip has no people sheet: the faces are only shown.
    var tappable = true

    var body: some View {
        ZStack(alignment: .bottomLeading) {
            CoverView(trip: trip, size: "preview")
            if trip.hasCover {
                LinearGradient(stops: [.init(color: .clear, location: 0.35), .init(color: .black.opacity(0.62), location: 1)], startPoint: .top, endPoint: .bottom)
            }
            VStack(alignment: .leading, spacing: 2) {
                // A long name gets smaller before it is cut: 40 characters stay whole on the narrowest iPhone.
                Text(trip.title).font(.outfit(32, 700)).tracking(-0.6).foregroundStyle(.white).lineLimit(2).minimumScaleFactor(0.75)
                Text(trip.dates).font(.inter(15, 500)).foregroundStyle(.white.opacity(0.88))
            }
            .padding(20)
        }
        .frame(height: 236)
        .frame(maxWidth: .infinity)
        .overlay(alignment: .topTrailing) {
            Button(action: onPeople) {
                FaceStack(people: trip.people, extra: trip.extraPeople, ring: .white.opacity(0.9), size: 34)
            }
            .buttonStyle(PressStyle(scale: 0.92))
            .disabled(!tappable)
            .accessibilityLabel(tappable ? "Mensen en delen" : "Reizigers")
            .padding(14)
        }
        .clipShape(UnevenRoundedRectangle(topLeadingRadius: 30, bottomLeadingRadius: 6, bottomTrailingRadius: 6, topTrailingRadius: 30))
    }
}

/// The figures of a trip, joined to the cover above in the trip's tone. As the web (lib/tripFacts.ts) and Android:
/// the first four that have something to say, in a fixed order: distance, days, stops (only for a route of two
/// or more), photos, travellers (more than you alone), countries. Before a trip starts: days to go first, and
/// distance and photos wait for the trip itself; a trip under way counts as started. While the server has not
/// answered, the tiles wait in their place.
struct FactsRow: View {
    let trip: Trip
    var photos: Int?
    var tone: Color? = nil
    var stopsKnown = true
    /// Where the km page grows out of, and what a tap on the kilometres does (the km page, ReachView).
    var ns: Namespace.ID? = nil
    var onKm: (() -> Void)? = nil
    @Environment(\.colorScheme) private var scheme
    @Environment(\.buttonPair) private var buttonPair
    /// The figures picked in trip settings; read here so a new pick shows at once.
    @AppStorage("tripFacts") private var factsData: Data?

    /// Stops as the server counts them for this figure: every route stop, a day trip once per place.
    static func stopCount(_ trip: Trip) -> Int {
        TripFigures.stopPlaceCount(
            route: trip.stops.map { (lat: $0.at.lat, lon: $0.at.lon) },
            dayTrips: trip.stops.flatMap(\.dayTrips).map { (lat: $0.at.lat, lon: $0.at.lon) }
        )
    }

    /// Countries as the server counts them: stops and day trips, not an unknown one, not home.
    /// Before the stops are in, the trip list's countries stand in; the stops' own count follows and rolls if it differs.
    static func countryCount(_ trip: Trip) -> Int {
        if trip.stops.isEmpty { return TripFigures.countryCount(codes: trip.countryCodes.map { Optional($0) }) }
        return TripFigures.countryCount(codes: trip.stops.flatMap { [TripFigures.code(ofFlag: $0.flag)] + $0.dayTrips.map { TripFigures.code(ofFlag: $0.flag) } })
    }

    /// The km tile's label on a city trip (see CityTrip).
    static let kmHome = "km van huis"

    /// The fixed order the figures are topped up in, as Android and the web (`FactOrder`, `lib/tripFacts.ts`).
    static let order = ["km", "days", "stops", "photos", "travellers", "countries"]

    static func facts(_ trip: Trip, photos: Int?, stopsKnown: Bool) -> [(String?, String)] {
        let stops = stopCount(trip)
        let nonGuests = trip.members.filter { $0.role != "GUEST" && !$0.pending }.count
        let travellers = nonGuests > 0 ? nonGuests : trip.people.count + trip.extraPeople
        let countries = countryCount(trip)
        let countryFact: (String?, String)? = countries > 0 ? ("\(countries)", countries == 1 ? "land" : "landen") : nil
        // As Android and the web: the figures picked in the trip's settings first, in their order, then the fixed
        // order; only figures that have something to say, so an empty trip never shows "0 stops" or "0 landen".
        let chosen = Prefs.facts(trip.id) ?? []
        func pick(_ available: [String: (String?, String)], _ max: Int) -> [(String?, String)] {
            var seen = Set<String>()
            return Array((chosen + order).filter { seen.insert($0).inserted }.compactMap { available[$0] }.prefix(max))
        }
        if let toGo = trip.startsInDays {
            var available: [String: (String?, String)] = [:]
            available["days"] = ("\(trip.days)", trip.days == 1 ? "dag" : "dagen")
            if !stopsKnown { available["stops"] = (nil, "stops") } else if stops > 1 { available["stops"] = ("\(stops)", "stops") }
            if travellers > 1 { available["travellers"] = ("\(travellers)", "reizigers") }
            available["countries"] = countryFact
            return [("\(toGo)", toGo == 1 ? "dag tot vertrek" : "dagen tot vertrek")] + pick(available, 3)
        }
        // As on Android: while the page's own stops and photos are on their way, the tiles already stand with their
        // label, filled from what the trip list knows; only a number nobody knows yet waits as empty space.
        // Best of all, what this page itself counted the last time it was open, so the figures stand right at once.
        let photosWaiting = trip.remoteId != nil && photos == nil
        let shots = photos ?? trip.photos
        let guessPhotos = FactsMemory.photos(trip.id) ?? trip.photos
        let rememberedStops = FactsMemory.stops(trip.id)
        var available: [String: (String?, String)] = [:]
        // A city trip says how far it is from home rather than the few kilometres walked there (CityTrip).
        available["km"] = CityTrip.of(trip).map { (Format.number($0.km), kmHome) }
            ?? trip.km.flatMap { $0 > 0 ? (Format.number($0), "kilometer") : nil }
        if trip.days > 0 { available["days"] = ("\(trip.days)", trip.days == 1 ? "dag" : "dagen") }
        if !stopsKnown { available["stops"] = (rememberedStops.flatMap { $0 > 1 ? "\($0)" : nil }, "stops") }
        else if stops > 1 { available["stops"] = ("\(stops)", "stops") }
        // A trip the list says has no photos gets no waiting tile: it stood empty and then went again (Mark).
        if photosWaiting { if guessPhotos > 0 { available["photos"] = (Format.number(guessPhotos), guessPhotos == 1 ? "foto" : "foto's") } }
        else if shots > 0 { available["photos"] = (Format.number(shots), shots == 1 ? "foto" : "foto's") }
        if travellers > 1 { available["travellers"] = ("\(travellers)", "reizigers") }
        available["countries"] = countryFact
        return pick(available, 4)
    }

    @State private var openedAt = Date()
    /// The figures on screen: a change once the page is open waits until it has settled, then rolls over.
    @State private var held: [(String?, String)]? = nil
    /// On while a figure the page checked turns out different and rolls to its new value.
    @State private var roll = false

    var body: some View {
        let _ = factsData
        let known = FactsRow.facts(trip, photos: photos, stopsKnown: stopsKnown)
        // Until the page's own stops and photos are in, the row this trip showed last time stands, so it opens with all
        // its figures at once and never gets a fourth a moment later (Mark).
        let loading = !stopsKnown || (trip.remoteId != nil && photos == nil)
        let fresh = loading ? (FactsMemory.row(trip.id).flatMap { $0.count >= known.count ? $0 : nil } ?? known) : known
        let items: [(String?, String)] = fresh.enumerated().map { i, f in
            // Only the same figure (same label, same place) holds its old number; anything else shows as it is.
            guard let held, held.count == fresh.count, held[i].1 == f.1, let old = held[i].0, f.0 != nil else { return f }
            return (old, f.1)
        }
        // Lively, not darker (Mark): the page's light tint of the cover with a deep ink of the same hue.
        let tile = buttonPair.tint
        return TileRow(spacing: 4) {
            ForEach(Array(items.enumerated()), id: \.offset) { i, item in
                VStack(alignment: .leading, spacing: 2) {
                    // Waiting for the server: empty space of the number's exact height, no grey block and never a
                    // wrong 0; the number fades in there the moment it is known.
                    Text(item.0 ?? "0")
                        .font(.outfit(21, 700))
                        .tracking(-0.4)
                        .foregroundStyle(buttonPair.ink)
                        .lineLimit(1)
                        .minimumScaleFactor(0.7)
                        .opacity(item.0 == nil ? 0 : 1)
                        .contentTransition(.numericText())
                    Text(item.1).font(.inter(12, 500)).foregroundStyle(buttonPair.ink.opacity(0.78)).lineLimit(2)
                    Spacer(minLength: 0)
                }
                .frame(maxWidth: .infinity, maxHeight: .infinity, alignment: .leading)
                // A longer label gets a wider tile, so it reads whole: days to go, or how far from home.
                .layoutValue(key: TileWeight.self, value: item.1 == FactsRow.kmHome ? 1.3 : 1)
                .padding(12)
                .background(tile)
                .clipShape(UnevenRoundedRectangle(
                    topLeadingRadius: 6, bottomLeadingRadius: i == 0 ? 24 : 6,
                    bottomTrailingRadius: i == items.count - 1 ? 24 : 6, topTrailingRadius: 6
                ))
                .modifier(KmTile(on: (item.1 == "kilometer" || item.1 == FactsRow.kmHome) && item.0 != nil ? onKm : nil, ns: ns))
            }
        }
        .fixedSize(horizontal: false, vertical: true)
        .animation(roll ? .smooth(duration: 0.42) : (Date().timeIntervalSince(openedAt) < 4 ? nil : .calm), value: items.map { ($0.0 ?? "") + $0.1 })
        .task(id: (loading ? "wait|" : "done|") + fresh.map { ($0.0 ?? "-") + $0.1 }.joined(separator: "|")) {
            // Keep what this page counted for the next time it opens.
            if !loading { FactsMemory.keepRow(trip.id, known) }
            if stopsKnown, trip.remoteId != nil { FactsMemory.keep(trip.id, stops: FactsRow.stopCount(trip)) }
            if let photos { FactsMemory.keep(trip.id, photos: photos) }
            let values = fresh
            if held == nil || held?.map(\.1) != fresh.map(\.1) { held = values; return }
            // A number that arrives simply stands there. One the page checked and found different rolls up or down to
            // its new value (Mark), once the page has settled, so you see it change.
            let corrected = zip(held ?? [], values).contains { old, new in old.0 != nil && new.0 != nil && old.0 != new.0 }
            if !corrected {
                var quiet = Transaction(animation: nil)
                quiet.disablesAnimations = true
                withTransaction(quiet) { held = values }
                return
            }
            let wait = 0.9 - Date().timeIntervalSince(openedAt)
            if wait > 0 { try? await Task.sleep(for: .seconds(wait)) }
            roll = true
            held = values
            try? await Task.sleep(for: .seconds(0.5))
            roll = false
        }
    }
}

private nonisolated struct TileWeight: LayoutValueKey { static let defaultValue = 1.0 }

/// The figure tiles side by side, each as wide as its weight says (the km-from-home tile 1.3, the others 1), all as
/// tall as the tallest, as on Android.
private struct TileRow: Layout {
    var spacing: CGFloat

    private func widths(_ subviews: Subviews, in total: CGFloat) -> [CGFloat] {
        let weights = subviews.map { $0[TileWeight.self] }
        let room = max(0, total - spacing * CGFloat(max(0, subviews.count - 1)))
        let sum = weights.reduce(0, +)
        return weights.map { sum > 0 ? room * $0 / sum : 0 }
    }

    func sizeThatFits(proposal: ProposedViewSize, subviews: Subviews, cache: inout ()) -> CGSize {
        let total = proposal.width ?? 320
        let w = widths(subviews, in: total)
        let h = zip(subviews, w).map { $0.sizeThatFits(.init(width: $1, height: nil)).height }.max() ?? 0
        return CGSize(width: total, height: h)
    }

    func placeSubviews(in bounds: CGRect, proposal: ProposedViewSize, subviews: Subviews, cache: inout ()) {
        var x = bounds.minX
        for (view, w) in zip(subviews, widths(subviews, in: bounds.width)) {
            view.place(at: CGPoint(x: x, y: bounds.minY), anchor: .topLeading, proposal: .init(width: w, height: bounds.height))
            x += w + spacing
        }
    }
}

/// The kilometres tile opens the km page, growing out of the tile as a trip grows out of its card.
private struct KmTile: ViewModifier {
    let on: (() -> Void)?
    let ns: Namespace.ID?

    func body(content: Content) -> some View {
        if let on, let ns {
            content
                .matchedTransitionSource(id: "reach", in: ns)
                .contentShape(.rect)
                .onTapGesture { Haptic.tap(); on() }
                .accessibilityAddTraits(.isButton)
                .accessibilityHint("Hoe ver dat in één rechte lijn is")
        } else {
            content
        }
    }
}

/// The figures a trip's page counted the last time it was open (stops, photos), kept on the phone so the page
/// opens with them at once instead of a guess from the trip list that changes a moment later.
enum FactsMemory {
    private static let d = UserDefaults.standard
    // "places", not "stops": the stops figure now counts day trips too (TripFigures.stopPlaceCount), so a count
    // kept before that is not shown for a moment and then corrected.
    static func stops(_ id: String) -> Int? { d.object(forKey: "facts.\(id).places") as? Int }
    static func photos(_ id: String) -> Int? { d.object(forKey: "facts.\(id).photos") as? Int }
    private static var rows: [String: String] = [:]
    private static let unit = "\u{1F}", record = "\u{1E}", group = "\u{1D}"
    private static var language: String { Locale.current.language.languageCode?.identifier ?? "nl" }
    /// The figures (value, label) this trip showed last time, in the language the app speaks now.
    static func row(_ id: String) -> [(String?, String)]? {
        guard let raw = rows[id] ?? d.string(forKey: "facts.\(id).row") else { return nil }
        rows[id] = raw
        let parts = raw.components(separatedBy: group)
        guard parts.count == 2, parts[0] == language, !parts[1].isEmpty else { return nil }
        return parts[1].components(separatedBy: record).map { e in
            let v = e.components(separatedBy: unit)
            return (v.first.flatMap { $0.isEmpty ? nil : $0 }, v.count > 1 ? v[1] : "")
        }
    }
    static func keepRow(_ id: String, _ row: [(String?, String)]) {
        guard !row.isEmpty else { return }
        let raw = language + group + row.map { ($0.0 ?? "") + unit + $0.1 }.joined(separator: record)
        guard rows[id] != raw else { return }
        rows[id] = raw
        d.set(raw, forKey: "facts.\(id).row")
    }
    static func keep(_ id: String, stops: Int? = nil, photos: Int? = nil) {
        if let stops, self.stops(id) != stops { d.set(stops, forKey: "facts.\(id).places") }
        if let photos, self.photos(id) != photos { d.set(photos, forKey: "facts.\(id).photos") }
    }
}

/// The trip on MapKit: the route in the trip's colour (dotted before the trip), flights as grey dashed bows
/// with a small grey airport dot where one starts or ends away from a stop, the stops as numbered dots, and
/// your photos as round thumbnails grouped per half zoom step, as on Android (a tap opens that group's photos).
struct TripMap: View {
    let trip: Trip
    var interactive = false
    var satellite = false
    var position: Binding<MapCameraPosition>?
    var photos: [Media] = []
    /// One day picked on the map: the rest of the trip goes faint under that day's own route and stops.
    var focus: MapFocus? = nil
    /// Where the photo viewer grows out of and closes back into: each pin is a source named "pin-" and its front id.
    var ns: Namespace.ID? = nil
    /// The cover's colour: the ground of the map leans towards it, a little (not on the satellite photo).
    var tint: Color? = nil
    /// A tapped pin: its photos, the one in front first.
    var onGroup: ([Media], Media) -> Void = { _, _ in }
    @Environment(\.colorScheme) private var scheme
    @AppStorage("mapStyle") private var look = MapLook.positron.rawValue
    /// What the camera shows across, for the stops a pin covers (told when the camera stops).
    @State private var span: MKCoordinateSpan?
    @State private var width: CGFloat = 400
    /// The live camera, while it moves: the zoom decides the half step, the span how far a glide reaches.
    @State private var liveSpan: MKCoordinateSpan?
    /// The half zoom step the photos are grouped at; it only changes when the camera crosses a step, so panning or
    /// a small pinch never regroups anything.
    @State private var step: Double?
    @State private var levels = PhotoLevels()
    /// What is drawn: every group by its front photo, and the groups that just joined another, on their way into it.
    @State private var shown: [String: ShownPin] = [:]
    @State private var lastGroups: [PhotoGroup]?
    /// The half zoom step and the stretch of world the dashed lines are cut for (see `Geo.dashes`).
    @State private var dashZoom: Double?
    @State private var dashArea: Geo.Area?

    var body: some View {
        Group {
            if let position {
                Map(position: position, interactionModes: interactive ? [.pan, .zoom] : []) { content }
            } else {
                Map(initialPosition: .rect(trip.mapRect()), interactionModes: interactive ? [.pan, .zoom] : []) { content }
            }
        }
        .mapStyle(satellite ? MapLook.satellite.style : MapLook.chosen(look).style)
        .mapControlVisibility(.hidden)
        .onMapCameraChange(frequency: .onEnd) { ctx in span = ctx.region.span; placeDashes(ctx.region) }
        .onMapCameraChange(frequency: .continuous) { ctx in
            liveSpan = ctx.region.span
            if halfStep(ctx.region.span) != dashZoom { placeDashes(ctx.region) }
            let next = PhotoLevels.step(zoom: zoom(ctx.region.span))
            if next != step { step = next; regroup() }
        }
        .onGeometryChange(for: CGFloat.self) { $0.size.width } action: { width = $0 }
        .onAppear { regroup() }
        .onChange(of: photos.map(\.id)) { regroup() }
    }

    private func halfStep(_ span: MKCoordinateSpan?) -> Double { (zoom(span) * 2).rounded(.down) / 2 }

    /// The dashes are cut again at each half zoom step, and for the view plus a screen around it once the camera
    /// stops, so there are never thousands of them and the ones in sight are always there.
    private func placeDashes(_ region: MKCoordinateRegion) {
        dashZoom = halfStep(region.span)
        let c = Geo.mercator(LonLat(region.center.longitude, region.center.latitude))
        let half = 1.5 * region.span.longitudeDelta / 360
        dashArea = Geo.Area(x0: c.0 - half, y0: c.1 - 2.5 * half, x1: c.0 + half, y1: c.1 + 2.5 * half)
    }

    private func dashed(_ line: [LonLat], dash: Double, gap: Double) -> [[CLLocationCoordinate2D]] {
        Geo.dashes(line, dash: dash, gap: gap, zoom: dashZoom ?? halfStep(span), area: dashArea).map { $0.map(\.coordinate) }
    }

    /// The camera's zoom as MapLibre counts it (the world 512 points wide at zoom 0), so the steps match Android.
    private func zoom(_ span: MKCoordinateSpan?) -> Double {
        let delta = span?.longitudeDelta ?? trip.mapSpanDegrees
        return log2(360 * Double(max(width, 1)) / (512 * max(delta, 1e-6)))
    }

    /// A line's width that follows the zoom, as Android's: thin over a whole country, where a thick line hides where
    /// you went, its full width from city level in. Goes by the half step, so it changes as seldom as the photos regroup.
    private func wide(_ far: CGFloat, _ near: CGFloat) -> CGFloat {
        let t = min(max(((step ?? zoom(span)) - 4) / 6, 0), 1)
        return far + (near - far) * CGFloat(t)
    }

    /// Points on screen between two photos at the camera's zoom, for a pin gliding from one spot to another.
    private func offset(from a: Media, to b: Media) -> CGSize {
        guard let la = a.lat, let lo = a.lon, let lb = b.lat, let lob = b.lon else { return .zero }
        let delta = (liveSpan ?? span)?.longitudeDelta ?? trip.mapSpanDegrees
        let k = Double(max(width, 1)) / max(delta, 1e-6)
        return CGSize(width: (lo - lob) * k, height: -(TripMap.mercY(la) - TripMap.mercY(lb)) * k)
    }

    /// Passing a half step, groups split or join as one movement: the photos of a group that splits glide out of it
    /// to their own spots, a group that joins another glides into it and fades there. The photo in front stays the
    /// same photo the whole way.
    private func regroup() {
        levels.use(photos)
        let groups = levels.at(step ?? PhotoLevels.step(zoom: zoom(span)))
        let before = lastGroups
        lastGroups = groups
        let now = Set(groups.map(\.front.id))
        func holder(_ list: [PhotoGroup]?, _ id: String) -> PhotoGroup? { list?.first { g in g.members.contains { $0.id == id } } }
        var next = shown
        // Gone from the photos altogether (another day picked): no glide, simply away.
        let ids = Set(photos.map(\.id))
        next = next.filter { ids.contains($0.value.group.front.id) }
        for g in groups {
            if let old = next[g.front.id], !old.leaving {
                next[g.front.id] = ShownPin(group: g, from: old.from, leaving: false, born: old.born)
            } else {
                // New on the map: out of the group it was part of a moment ago (or simply there at the first draw).
                let parent = before == nil ? nil : holder(before, g.front.id)
                let from = parent.map { offset(from: $0.front, to: g.front) } ?? .zero
                next[g.front.id] = ShownPin(group: g, from: from, leaving: false, born: UUID())
            }
        }
        for (key, pin) in next where !now.contains(key) && !pin.leaving {
            // Joined another group: into that group's spot, fading there, then gone.
            let into = holder(groups, key).map { offset(from: $0.front, to: pin.group.front) } ?? .zero
            let born = UUID()
            next[key] = ShownPin(group: pin.group, from: into, leaving: true, born: born)
            DispatchQueue.main.asyncAfter(deadline: .now() + 0.36) {
                if shown[key]?.born == born { shown[key] = nil }
            }
        }
        shown = next
    }

    private var flightGrey: Color { scheme == .dark || satellite ? Color(hex: 0x9AA4B3) : Color(hex: 0x8A94A3) }

    /// The world in four quarters, each edge at most a quarter of the way round, so MapKit never takes a short cut.
    private static let quarters: [[CLLocationCoordinate2D]] = stride(from: -180.0, to: 180.0, by: 90.0).map { lon in
        [.init(latitude: -85, longitude: lon), .init(latitude: 85, longitude: lon),
         .init(latitude: 85, longitude: lon + 90), .init(latitude: -85, longitude: lon + 90)]
    }

    @MapContentBuilder private var content: some MapContent {
        let color = Geo.legible(trip.color, dark: scheme == .dark || satellite)
        // A thin wash of the cover's colour over land, water and roads, under the labels and the trip's own lines:
        // warmer under a yellow cover, cooler under a blue one (Mark).
        if let tint, !satellite, MapLook.chosen(look) != .satellite {
            ForEach(Array(Self.quarters.enumerated()), id: \.offset) { _, quarter in
                MapPolygon(coordinates: quarter)
                    .foregroundStyle(Vibe.ground(tint).opacity(Vibe.groundAmount))
                    .mapOverlayLevel(level: .aboveRoads)
            }
        }
        let pieces = trip.pieces
        // With one day picked the whole trip stays as a faint guide under that day's own line.
        let faint = focus == nil ? 1.0 : 0.28
        // Every dashed line is drawn as short plain lines (see `Geo.dashes`): a trip still to come as dots, a stretch
        // without points as dashes in its colour.
        if trip.upcoming {
            let dots = pieces.runs.flatMap { dashed($0, dash: 1, gap: 8) }
            ForEach(Array(dots.enumerated()), id: \.offset) { _, dot in
                MapPolyline(coordinates: dot).stroke(color.opacity(faint), style: StrokeStyle(lineWidth: wide(2.2, 3), lineCap: .round))
            }
        } else {
            ForEach(Array(pieces.runs.enumerated()), id: \.offset) { _, run in
                MapPolyline(coordinates: run.map(\.coordinate))
                    .stroke(color.opacity(faint), style: StrokeStyle(lineWidth: wide(2.2, 4), lineCap: .round, lineJoin: .round))
            }
        }
        let gapDashes = pieces.gaps.flatMap { dashed([$0.0, $0.1], dash: 2, gap: 7) }
        ForEach(Array(gapDashes.enumerated()), id: \.offset) { _, d in
            MapPolyline(coordinates: d).stroke(color.opacity(0.7 * faint), style: StrokeStyle(lineWidth: wide(1.8, 2.5), lineCap: .round))
        }
        // A flight is drawn, not recorded, so it never takes the trip's colour: short grey dashes with clear gaps.
        let flightDashes = pieces.bows.flatMap { dashed(Geo.flightArc($0.0, $0.1), dash: 2.4, gap: 7.5) }
        ForEach(Array(flightDashes.enumerated()), id: \.offset) { _, d in
            MapPolyline(coordinates: d).stroke(flightGrey.opacity(faint), style: StrokeStyle(lineWidth: 2.2, lineCap: .round))
        }
        if let focus {
            ForEach(Array(focus.route.enumerated()), id: \.offset) { _, line in
                MapPolyline(coordinates: line.map(\.coordinate))
                    .stroke(color, style: StrokeStyle(lineWidth: wide(2.6, 4.5), lineCap: .round, lineJoin: .round))
            }
        }
        ForEach(Array(pieces.airports.enumerated()), id: \.offset) { _, at in
            Annotation("", coordinate: at.coordinate, anchor: .center) {
                Circle().fill(flightGrey).frame(width: 9, height: 9)
                    .padding(2)
                    .background(scheme == .dark || satellite ? Color.black : Color.white, in: .circle)
            }
            .annotationTitles(.hidden)
        }
        let groups = lastGroups ?? []
        ForEach(visibleStops(groups), id: \.number) { item in
            Annotation(item.stop.name, coordinate: item.stop.at.coordinate, anchor: .center) {
                StopDot(number: item.number, color: color, upcoming: trip.upcoming)
            }
            .annotationTitles(interactive ? .automatic : .hidden)
        }
        // The ones on their way into another group first, so they pass under the pins that stay.
        let pins = shown.values.sorted { $0.leaving && !$1.leaving }
        ForEach(pins, id: \.id) { pin in
            Annotation("", coordinate: CLLocationCoordinate2D(latitude: pin.group.front.lat ?? 0, longitude: pin.group.front.lon ?? 0), anchor: .center) {
                PhotoPin(media: pin.group.front, count: pin.group.members.count, ring: color, from: pin.from, leaving: pin.leaving, ns: ns) {
                    Haptic.tap()
                    onGroup(pin.group.members, pin.group.front)
                }
            }
            .annotationTitles(.hidden)
        }
    }

    static func mercY(_ lat: Double) -> Double { log(tan(.pi / 4 + max(-85, min(85, lat)) * Geo.rad / 2)) / Geo.rad }

    /// The numbered stops, without the ones a photo pin would cover: a number half under a round photo (and its
    /// count) reads as a mistake, and the photo already marks the place.
    private func visibleStops(_ groups: [PhotoGroup]) -> [(number: Int, stop: Stop)] {
        let all = focus.map { f in trip.mapStops.filter { f.stops.contains($0.stop.name) } } ?? trip.mapStops
        guard !groups.isEmpty else { return all }
        // Half a pin, half a dot and the count badge, in points at the camera's real zoom (not the rounded
        // level of the grouping, which can make a pin count up to twice as wide).
        let delta = span?.longitudeDelta ?? trip.mapSpanDegrees
        let near = 38 * delta / Double(max(width, 1))
        let pins = groups.compactMap { g -> (Double, Double)? in
            guard let lat = g.front.lat, let lon = g.front.lon else { return nil }
            return (lon, TripMap.mercY(lat))
        }
        return all.filter { item in
            let x = item.stop.at.lon, y = TripMap.mercY(item.stop.at.lat)
            return !pins.contains { abs($0.0 - x) < near && abs($0.1 - y) < near }
        }
    }

}

/// A group of photos on the map: `front` is the one shown, the others are counted on it.
struct PhotoGroup {
    let front: Media
    let members: [Media]
}

/// A pin as drawn: its group, where it glides from (in points, out of its parent) or into (when leaving).
struct ShownPin {
    let group: PhotoGroup
    let from: CGSize
    let leaving: Bool
    let born: UUID
    var id: String { group.front.id + (leaving ? "~" : "") }
}

/// The groups at every half zoom step, as Android (and Hiero's stickers): worked out from close up downwards, each
/// step from the step above it, so zooming out only ever joins groups and zooming in only splits them, and the photo
/// in front of a group stays in front of the bigger group it joins. Each step is worked out once, then kept.
final class PhotoLevels {
    private static let top = 17.0
    private var ids: [String] = []
    private var byStep: [Double: [PhotoGroup]] = [:]
    private var lowest = PhotoLevels.top

    static func step(zoom: Double) -> Double { min(top, max(0, (zoom * 2).rounded(.down) / 2)) }

    /// Starts over when the photos change (another day, more photos).
    func use(_ photos: [Media]) {
        let located = photos.filter { $0.lat != nil && $0.lon != nil && !$0.video }
        let now = located.map(\.id)
        guard now != ids else { return }
        ids = now
        lowest = PhotoLevels.top
        byStep = [PhotoLevels.top: PhotoLevels.join(located.map { PhotoGroup(front: $0, members: [$0]) }, zoom: PhotoLevels.top, reach: 2)]
    }

    func at(_ step: Double) -> [PhotoGroup] {
        let step = min(PhotoLevels.top, max(0, step))
        // A pin and the count on its corner: groups closer than that join.
        while lowest > step {
            let next = lowest - 0.5
            byStep[next] = PhotoLevels.join(byStep[lowest] ?? [], zoom: next, reach: 50)
            lowest = next
        }
        return byStep[step] ?? []
    }

    /// Where a spot lies at a zoom, in map points (Web Mercator, 512 points wide at zoom 0, as MapLibre).
    private static func point(_ m: Media, zoom: Double) -> (Double, Double) {
        let size = 512 * pow(2, zoom)
        let s = sin(max(-85, min(85, m.lat ?? 0)) * .pi / 180)
        return (((m.lon ?? 0) + 180) / 360 * size, (0.5 - log((1 + s) / (1 - s)) / (4 * .pi)) * size)
    }

    /// Joins groups whose front photos lie closer than `reach` points at `zoom`, the biggest first: the biggest keeps
    /// its front, so a group stands where most of its photos are rather than where the first one was taken (Mark: 99
    /// photos at the train window, and zoomed in nearly all of them were in Granada). Groups of one size keep their
    /// order. A grid of cells as wide as `reach` keeps it quick for hundreds of photos.
    private static func join(_ groups: [PhotoGroup], zoom: Double, reach: Double) -> [PhotoGroup] {
        var fronts: [Media] = [], members: [[Media]] = [], spots: [(Double, Double)] = []
        var cells: [Int64: [Int]] = [:]
        func cell(_ x: Int64, _ y: Int64) -> Int64 { x &* 1_000_003 &+ y }
        let biggestFirst = groups.enumerated().sorted {
            $0.element.members.count != $1.element.members.count
                ? $0.element.members.count > $1.element.members.count
                : $0.offset < $1.offset
        }.map(\.element)
        for g in biggestFirst {
            let at = point(g.front, zoom: zoom)
            let cx = Int64((at.0 / reach).rounded(.down)), cy = Int64((at.1 / reach).rounded(.down))
            var near = -1
            for dx in -1...1 { for dy in -1...1 { for i in cells[cell(cx + Int64(dx), cy + Int64(dy))] ?? [] {
                if (near < 0 || i < near) && hypot(spots[i].0 - at.0, spots[i].1 - at.1) < reach { near = i }
            } } }
            if near >= 0 {
                members[near] += g.members
            } else {
                fronts.append(g.front); members.append(g.members); spots.append(at)
                cells[cell(cx, cy), default: []].append(fronts.count - 1)
            }
        }
        return fronts.indices.map { PhotoGroup(front: fronts[$0], members: members[$0]) }
    }
}

/// One day on the map: its own recorded route, and the names of the stops where it was spent.
struct MapFocus: Equatable {
    var route: [[LonLat]]
    var stops: Set<String>
}

/// "Hele reis" or the day the map shows, as on Android: a glass pill on the map, lit in the accent while one day is
/// picked, that opens the list of days in a sheet.
struct MapDayPill: View {
    let trip: Trip
    let days: [(day: Date, photos: Int)]
    @Binding var day: Date?
    @State private var open = false

    private static let weekdays = ["zo", "ma", "di", "wo", "do", "vr", "za"]

    /// "di 7 jul": short enough for the pill.
    static func label(_ d: Date) -> String {
        "\(weekday(d)) \(Format.shortDay(d))"
    }

    static func weekday(_ d: Date) -> String { weekdays[(Format.calendar.component(.weekday, from: d) - 1) % 7] }

    var body: some View {
        Button {
            Haptic.tap()
            open = true
        } label: {
            HStack(spacing: 6) {
                Image(systemName: "calendar").font(.system(size: 14, weight: .semibold))
                Text(day.map(MapDayPill.label) ?? "Hele reis").font(.outfit(15, 600)).lineLimit(1)
                    .contentTransition(.interpolate)
                Image(systemName: "chevron.down").font(.system(size: 11, weight: .bold))
            }
            .foregroundStyle(day == nil ? Brand.ink : .white)
            .padding(.horizontal, 16)
            .frame(height: 48)
            .contentShape(.capsule)
        }
        .buttonStyle(.plain)
        .glassEffect(day == nil ? .regular.interactive() : .regular.tint(Brand.accent).interactive(), in: .capsule)
        .animation(.calm, value: day)
        .accessibilityLabel("Dag op de kaart")
        .sheet(isPresented: $open) {
            MapDaySheet(trip: trip, days: days, day: day) { picked in
                Haptic.select()
                withAnimation(.calm) { day = picked }
            }
        }
    }
}

/// The list of days, as on Android: the whole trip above a line, every day under it. Each row: a date tile on the left
/// (the number big, the weekday small), where you were that day as the title with "Dag 3" under it, and its photos on
/// the right; the chosen row turns warm, its tile fills with the accent and a check takes the place of the count.
/// The rows' corners follow the sheet's own.
struct MapDaySheet: View {
    let trip: Trip
    let days: [(day: Date, photos: Int)]
    let day: Date?
    let onPick: (Date?) -> Void
    @Environment(\.dismiss) private var dismiss

    var body: some View {
        let first = trip.start ?? days.first?.day
        ScrollView {
            VStack(alignment: .leading, spacing: 4) {
                Text("Dag op de kaart").font(.outfit(22, 650)).foregroundStyle(Brand.ink)
                    .padding(.horizontal, 8)
                Text("Kies één dag om alleen die route en die foto's te zien.")
                    .font(.inter(13.5, 500)).foregroundStyle(Brand.inkSoft)
                    .padding(.horizontal, 8)
                    .padding(.bottom, 12)
                row(chosen: day == nil, title: "Hele reis", subtitle: Format.days(days.count), photos: nil, value: nil) { fg in
                    Image(systemName: "calendar").font(.system(size: 20, weight: .semibold)).foregroundStyle(fg)
                }
                Rectangle().fill(Brand.line).frame(height: 1).padding(.horizontal, 12).padding(.vertical, 8)
                ForEach(days, id: \.day) { d in
                    // The tile already says the date; the line under the place says which day of the trip it was.
                    let nth = first.map { (Format.calendar.dateComponents([.day], from: Format.calendar.startOfDay(for: $0), to: d.day).day ?? 0) + 1 }
                    let dayN = nth.map { "Dag \($0)" } ?? ""
                    let place = Timeline.stopOn(trip, d.day)?.name
                    row(chosen: day == d.day, title: place ?? dayN, subtitle: place != nil ? dayN : Format.shortDay(d.day), photos: d.photos, value: d.day) { fg in
                        VStack(spacing: 0) {
                            Text("\(Format.calendar.component(.day, from: d.day))").font(.outfit(18, 700))
                            Text(MapDayPill.weekday(d.day)).font(.inter(10.5, 600)).opacity(0.8)
                        }
                        .foregroundStyle(fg)
                    }
                }
            }
            .padding(.horizontal, 12)
            .padding(.top, 22)
            .padding(.bottom, 16)
        }
        .scrollIndicators(.hidden)
        .presentationDetents(days.count > 6 ? [.medium, .large] : [.medium])
        .presentationBackground(Brand.paper)
    }

    private func row(chosen: Bool, title: String, subtitle: String, photos: Int?, value: Date?, @ViewBuilder tile: (Color) -> some View) -> some View {
        Button {
            onPick(value)
            dismiss()
        } label: {
            HStack(spacing: 14) {
                tile(chosen ? .white : Brand.ink)
                    .frame(width: 46, height: 46)
                    .background(chosen ? Brand.accent : Brand.sunken, in: .rect(cornerRadius: 14))
                VStack(alignment: .leading, spacing: 1) {
                    Text(title).font(.outfit(16, 600)).foregroundStyle(Brand.ink).lineLimit(1)
                    Text(subtitle).font(.inter(13, 500)).foregroundStyle(Brand.inkSoft).lineLimit(1)
                }
                Spacer(minLength: 8)
                if chosen {
                    Image(systemName: "checkmark").font(.system(size: 17, weight: .bold)).foregroundStyle(Brand.accent)
                        .transition(.scale(scale: 0.7).combined(with: .opacity))
                } else if let photos, photos > 0 {
                    HStack(spacing: 5) {
                        Image(systemName: "camera").font(.system(size: 13, weight: .semibold))
                        Text("\(photos)").font(.inter(13, 600)).monospacedDigit()
                    }
                    .foregroundStyle(Brand.inkSoft)
                }
            }
            .padding(.leading, 10)
            .padding(.trailing, 16)
            .padding(.vertical, 10)
            .background(chosen ? Brand.accent.opacity(0.16) : Brand.raised,
                        in: ConcentricRectangle(corners: .concentric(minimum: .fixed(20)), isUniform: true))
            .contentShape(.rect)
        }
        .buttonStyle(PressStyle(scale: 0.98))
        .accessibilityAddTraits(chosen ? .isSelected : [])
    }
}

/// A photo on the map: a round thumbnail with a ring in the trip's colour, and the count on a group. New on the map
/// it glides out of its parent's spot (`from`), growing and coming in; leaving, it glides into the group it joins
/// and fades there. 320 ms on Android's emphasized curve, with nothing to do once it stands still.
struct PhotoPin: View {
    let media: Media
    let count: Int
    let ring: Color
    var from: CGSize = .zero
    var leaving = false
    var ns: Namespace.ID? = nil
    let action: () -> Void
    @State private var t: CGFloat

    static let glide = Animation.timingCurve(0.2, 0, 0, 1, duration: 0.32)

    init(media: Media, count: Int, ring: Color, from: CGSize = .zero, leaving: Bool = false, ns: Namespace.ID? = nil, action: @escaping () -> Void) {
        self.media = media
        self.count = count
        self.ring = ring
        self.from = from
        self.leaving = leaving
        self.ns = ns
        self.action = action
        _t = State(initialValue: leaving || from == .zero ? 1 : 0)
    }

    var body: some View {
        let scale = leaving ? 0.8 + 0.2 * t : 0.85 + 0.15 * t
        Button(action: action) {
            MediaView(media: media)
                .frame(width: 40, height: 40)
                .clipShape(.circle)
                .padding(3)
                .background(ring, in: .circle)
                .modifier(PinSource(id: "pin-\(media.id)", ns: leaving ? nil : ns))
                .overlay(alignment: .topTrailing) {
                    if count > 1 && !leaving {
                        Text(count > 99 ? "99+" : "\(count)")
                            .font(.outfit(11, 700))
                            .foregroundStyle(.white)
                            .padding(.horizontal, 6)
                            .padding(.vertical, 1)
                            .background(ring, in: .capsule)
                            .overlay { Capsule().strokeBorder(.white, lineWidth: 1.5) }
                            .offset(x: 8, y: -6)
                            .opacity(t)
                            .contentTransition(.numericText())
                            .animation(.calm, value: count)
                    }
                }
        }
        .buttonStyle(PressStyle(scale: 0.92))
        .disabled(leaving)
        .scaleEffect(scale)
        .opacity(leaving ? t : 0.4 + 0.6 * t)
        .offset(x: from.width * (1 - t), y: from.height * (1 - t))
        .onAppear {
            guard t != (leaving ? 0 : 1) else { return }
            withAnimation(PhotoPin.glide) { t = leaving ? 0 : 1 }
        }
        .accessibilityLabel(count > 1 ? "\(count) foto's" : "Foto openen")
    }
}

/// The pin as the place the viewer grows out of and closes back into, when there is a namespace for it.
private struct PinSource: ViewModifier {
    let id: String
    let ns: Namespace.ID?
    func body(content: Content) -> some View {
        if let ns { content.matchedTransitionSource(id: id, in: ns) { $0.clipShape(.rect(cornerRadius: 23)) } } else { content }
    }
}

/// A numbered dot for a stop: the trip's colour with a white ring.
struct StopDot: View {
    let number: Int
    let color: Color
    var upcoming = false

    var body: some View {
        Text("\(number)")
            .font(.outfit(11, 700))
            .foregroundStyle(.white)
            .frame(width: 20, height: 20)
            .background(color, in: .circle)
            .padding(2)
            .background(.white, in: .circle)
    }
}

extension Trip {
    /// Each place once, numbered by its first visit.
    var mapStops: [(number: Int, stop: Stop)] {
        var seen = Set<String>()
        var out: [(Int, Stop)] = []
        for (i, s) in stops.enumerated() where seen.insert(s.name).inserted { out.append((i + 1, s)) }
        return out
    }

    /// What frames the map, as Android's framePoints: the trip itself decides the view. With two stops or more the
    /// stops alone (the recorded route usually starts and ends at home, the drive to the airport, which pulled
    /// Amsterdam in and left Morocco small in a corner); otherwise the stops and the route, and only a trip that is
    /// nothing but flights is framed by its bows.
    private var mapPoints: [LonLat] {
        let at = stops.map(\.at)
        let own = at.count >= 2 ? at : at + route
        if own.count >= 2 { return own }
        return own + pieces.bows.flatMap { Geo.flightArc($0.0, $0.1, steps: 12) }
    }

    /// The part of the world the trip covers, with room on every side; `bottomRoom` adds a share of the height at
    /// the bottom for what laps over the map there.
    func mapRect(bottomRoom: Double = 0) -> MKMapRect {
        let points = mapPoints.map { MKMapPoint($0.coordinate) }
        guard let first = points.first else { return MKMapRect.world }
        var rect = MKMapRect(origin: first, size: MKMapSize(width: 0, height: 0))
        for p in points.dropFirst() { rect = rect.union(MKMapRect(origin: p, size: MKMapSize(width: 0, height: 0))) }
        // A city trip still shows its surroundings: at least about 40 km across.
        let minSide = 40_000 * MKMapPointsPerMeterAtLatitude(first.coordinate.latitude)
        let w = max(rect.size.width, minSide) * 1.5
        let h = max(rect.size.height, minSide) * 1.5
        return MKMapRect(x: rect.midX - w / 2, y: rect.midY - h / 2, width: w, height: h * (1 + bottomRoom))
    }

    /// The whole view's rect for a map of `size`, so the trip sits exactly inside the part left free by
    /// `insets` (the floating bar on top, the sheet's edge below), with a little air on every side.
    func fittedRect(size: CGSize, insets: EdgeInsets) -> MKMapRect {
        guard !mapPoints.isEmpty, size.width > 0, size.height > 0 else { return mapRect() }
        return Trip.fitted(mapPoints, size: size, insets: insets)
    }

    /// Any set of places fitted the same way, e.g. one day's route; `minMeters` keeps a small spread from
    /// zooming in to the street.
    static func fitted(_ places: [LonLat], size: CGSize, insets: EdgeInsets, minMeters: Double = 40_000) -> MKMapRect {
        let points = places.map { MKMapPoint($0.coordinate) }
        guard let first = points.first, size.width > 0, size.height > 0 else { return .world }
        var rect = MKMapRect(origin: first, size: MKMapSize(width: 0, height: 0))
        for p in points.dropFirst() { rect = rect.union(MKMapRect(origin: p, size: MKMapSize(width: 0, height: 0))) }
        // A city trip still shows its surroundings: at least about 40 km across.
        let minSide = minMeters * MKMapPointsPerMeterAtLatitude(first.coordinate.latitude)
        let rw = max(rect.size.width, minSide), rh = max(rect.size.height, minSide)
        let innerW = max(40, size.width - insets.leading - insets.trailing)
        let innerH = max(40, size.height - insets.top - insets.bottom)
        let scale = max(rw / innerW, rh / innerH)
        let innerMidX = insets.leading + innerW / 2, innerMidY = insets.top + innerH / 2
        return MKMapRect(
            x: rect.midX - innerMidX * scale, y: rect.midY - innerMidY * scale,
            width: size.width * scale, height: size.height * scale
        )
    }

    /// Roughly how many degrees the opening map shows across, before the camera has reported.
    var mapSpanDegrees: Double {
        let r = mapRect()
        return max(0.05, r.size.width / MKMapSize.world.width * 360)
    }
}

/// The map full screen: moving and zooming, map or satellite in one glass capsule, close in the corner.
struct FullMapView: View {
    let trip: Trip
    var photos: [Media] = []
    var focus: MapFocus? = nil
    var days: [(day: Date, photos: Int)] = []
    var day: Binding<Date?>? = nil
    var tint: Color? = nil
    @State private var satellite = false
    @State private var viewer: ViewerItem?
    @State private var viewerCurrent = ""
    @Namespace private var pins
    @State private var position: MapCameraPosition
    @State private var size: CGSize = .zero
    private static let insets = EdgeInsets(top: 130, leading: 36, bottom: 70, trailing: 36)
    @Environment(\.dismiss) private var dismiss
    @Namespace private var glass

    init(trip: Trip, photos: [Media] = [], focus: MapFocus? = nil, days: [(day: Date, photos: Int)] = [], day: Binding<Date?>? = nil, tint: Color? = nil) {
        self.trip = trip
        self.tint = tint
        self.photos = photos
        self.focus = focus
        self.days = days
        self.day = day
        _position = State(initialValue: .rect(trip.mapRect()))
    }

    /// The whole trip, or the day on show.
    private var frame: MKMapRect {
        guard let d = day?.wrappedValue, let focus else { return trip.fittedRect(size: size, insets: FullMapView.insets) }
        return Trip.fitted(TripView.focusPoints(trip, day: d, route: focus.route, photos: photos), size: size, insets: FullMapView.insets, minMeters: 8000)
    }

    var body: some View {
        TripMap(trip: trip, interactive: true, satellite: satellite, position: $position, photos: photos, focus: focus, ns: pins, tint: tint) { group, front in
            viewerCurrent = front.id
            viewer = ViewerItem(trip: trip, photos: group, start: front, source: "pin-\(front.id)")
        }
            .ignoresSafeArea()
            .fullScreenCover(item: $viewer) { item in
                PhotoViewer(item: item, current: $viewerCurrent)
                    .preferredColorScheme(.dark)
                    .navigationTransition(.zoom(sourceID: item.source ?? viewerCurrent, in: pins))
            }
            .onGeometryChange(for: CGSize.self) { $0.size } action: { new in
                guard new != size else { return }
                size = new
                position = .rect(frame)
            }
            .onChange(of: focus) { withAnimation(.smooth(duration: 0.5)) { position = .rect(frame) } }
            // Opened before the stops were read: framed again on them once they are there.
            .onChange(of: trip.stops.count) { withAnimation(.smooth(duration: 0.6)) { position = .rect(frame) } }
            .overlay(alignment: .bottomLeading) {
                if let day, days.count >= 2 {
                    MapDayPill(trip: trip, days: days, day: day)
                        .padding(.leading, 16)
                        .padding(.bottom, 8)
                }
            }
            .overlay(alignment: .top) {
                HStack(alignment: .top) {
                    GlassEffectContainer(spacing: 8) {
                        HStack(spacing: 8) {
                            HStack(spacing: 0) {
                                styleButton("Kaart", symbol: "map", on: !satellite) { satellite = false }
                                styleButton("Satelliet", symbol: "globe.europe.africa", on: satellite) { satellite = true }
                            }
                            .padding(3)
                            .glassEffect(.regular.interactive(), in: .capsule)

                            Button {
                                Haptic.tap()
                                withAnimation(.smooth) { position = .rect(frame) }
                            } label: {
                                Image(systemName: "scope").font(.system(size: 17, weight: .semibold)).frame(width: 44, height: 44)
                            }
                            .buttonStyle(.plain)
                            .glassEffect(.regular.interactive(), in: .circle)
                            .accessibilityLabel("Hele reis tonen")
                        }
                    }
                    Spacer()
                    Button { dismiss() } label: {
                        Image(systemName: "xmark").font(.system(size: 17, weight: .semibold)).frame(width: 44, height: 44)
                    }
                    .buttonStyle(.plain)
                    .glassEffect(.regular.interactive(), in: .circle)
                    .accessibilityLabel("Sluiten")
                }
                .padding(.horizontal, 16)
                .padding(.top, 4)
            }
    }

    private func styleButton(_ label: String, symbol: String, on: Bool, action: @escaping () -> Void) -> some View {
        Button {
            withAnimation(.calm) { action() }
        } label: {
            Image(systemName: symbol)
                .font(.system(size: 16, weight: .semibold))
                .foregroundStyle(.primary)
                .frame(width: 44, height: 38)
                .background {
                    if on { Capsule().fill(Color.primary.opacity(0.12)).matchedGeometryEffect(id: "on", in: glass) }
                }
        }
        .buttonStyle(.plain)
        .accessibilityLabel(label)
        .accessibilityAddTraits(on ? .isSelected : [])
    }
}
