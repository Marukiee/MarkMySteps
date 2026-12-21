import SwiftUI

/// Reizen: the globe with every trip on it, the next trip, then the past ones by year.
struct HomeView: View {
    var onAvatar: () -> Void
    /// A guest chooses to make an account: the login page opens on Account maken.
    var onRegister: () -> Void = {}
    /// Bumped when Reizen is chosen again from another tab: the page starts at the top.
    var resetToken = 0
    @Environment(Store.self) private var store
    @Environment(FollowStore.self) private var follows
    /// The open invitations, handed to the sheet as one batch: a sheet whose state was made before the list came in
    /// opened empty.
    @State private var inviteBatch: InviteBatch?
    @State private var askedInvites = false
    @State private var path: [String] = {
        guard let page = Launch.page, ["trip", "planner", "people", "mapstyle", "tripsettings", "reach"].contains(page) else { return [] }
        let fallback = page == "planner" ? "georgia" : "iceland"
        return [Store.shared.trip(for: Launch.trip ?? fallback, upcoming: page == "planner")?.id].compactMap { $0 }
    }()
    @State private var tab = 0
    @State private var newTrip = false
    /// Just the status bar: the globe runs up under it, the logo floats below it.
    @State private var topInset: CGFloat = 62
    @State private var deleting: Trip?
    @State private var leaving: Trip?
    @Namespace private var zoom
    private let sizes = CardSizes.shared

    var body: some View {
        NavigationStack(path: $path) {
            ScrollViewReader { proxy in
                ScrollView {
                    VStack(alignment: .leading, spacing: 0) {
                        hero.id("top")
                        // A guest's cards stand 64 pt up into the globe's foot (as on Android); the padding, not an offset,
                        // so the page ends where the cards end.
                        // One stack, so the -64 counts once for the whole column: on the loose parts of `content` it
                        // pulled every part up, and Gevolgd came to lie over the card of Nu onderweg.
                        VStack(alignment: .leading, spacing: 0) { content }
                            .padding(.horizontal, 16).padding(.top, showsOwn ? 0 : -64)
                            // A failed reload slides in above the trips and away again, never popping.
                            .animation(.calm, value: store.error)
                    }
                }
                .scrollIndicators(.hidden)
                .onGeometryChange(for: CGFloat.self) { $0.safeAreaInsets.top } action: { if $0 > 0 { topInset = $0 } }
                // The homepage runs full screen under the clock; once the cards scroll up, the system's soft scroll
                // edge keeps the clock readable over them, as on the other pages (Mark chose this, 17b).
                .ignoresSafeArea(.container, edges: .top)
                .background(Brand.paper)
                .onAppear {
                    guard Launch.page == "trips" || Launch.page == nil, let anchor = Launch.scroll else { return }
                    DispatchQueue.main.asyncAfter(deadline: .now() + 0.4) { proxy.scrollTo(anchor, anchor: UnitPoint(x: 0.5, y: 0.13)) }
                }
                .onChange(of: resetToken) {
                    guard path.isEmpty else { return }
                    proxy.scrollTo("top", anchor: .top)
                }
            }
            .navigationTitle("Reizen")
            .toolbar(.hidden, for: .navigationBar)
            .navigationDestination(for: String.self) { id in
                if let trip = store.trips.first(where: { $0.id == id }) ?? follows.trip(id: id) {
                    TripView(base: trip)
                        .navigationTransition(.zoom(sourceID: id, in: zoom))
                }
            }
            // A followed trip to open (a link, a notification): straight to it.
            .onChange(of: follows.openRequest, initial: true) { _, id in
                guard let id else { return }
                follows.openRequest = nil
                path = [id]
            }
            .sheet(isPresented: $newTrip) {
                NewTripSheet { id in path.append(id) }
            }
            // Trips you were invited to and have not answered, asked once the real trips are in.
            .task(id: store.live) {
                guard store.live, !askedInvites else { return }
                askedInvites = true
                var list: [Remote.Invite] = []
                if Launch.invitePreview {
                    list = store.trips.filter { $0.remoteId != nil }.prefix(2).enumerated().map { i, t in
                        Remote.Invite(id: t.id, title: t.title, owner: ["Sanne", "Joost"][i % 2], coverId: t.coverId, color: t.color)
                    }
                } else if let found = try? await Remote.invites() {
                    list = found
                }
                if !list.isEmpty { inviteBatch = InviteBatch(invites: list) }
            }
            .sheet(item: $inviteBatch) { batch in
                InviteSheet(invites: batch.invites, preview: Launch.invitePreview) { id in path.append(id) }
            }
        }
    }

    /// The globe edge to edge, up under the status bar, with the logo and your face floating on it.
    private var hero: some View {
        // Guest trips stay off the globe, as on the web. A guest's globe tours the trips they follow, close up on the
        // trip itself and centred on 14 degrees east, as on Android (Mark).
        GlobeHero(trips: showsOwn ? (store.live ? store.own : store.trips) : follows.trips.filter { !$0.route.isEmpty },
                  onOpen: { path.append($0) }, closeUp: !showsOwn, centerLon: showsOwn ? 8 : 14) { zoom in
            HStack(spacing: 8) {
                // The compass needle turns with the globe's zoom, as on the web: (scale - 1) x 660 degrees.
                CompassLogo(size: 34, needle: Double(zoom - 1) * 660)
                Text("MarkMySteps").font(.outfit(23, 620)).tracking(-0.4).foregroundStyle(Brand.ink)
                Spacer()
                // A guest has no account to open, as on Android: the way to one is in Instellingen.
                if showsOwn {
                    Button(action: onAvatar) { profileFace }
                        .buttonStyle(PressStyle(scale: 0.92))
                        .accessibilityLabel("Account en instellingen")
                }
            }
            .padding(.horizontal, 16)
            .padding(.top, topInset + 4)
        }
        .frame(height: topInset + 360)
        .frame(maxWidth: .infinity)
        .overlay(alignment: .bottom) {
            // A guest's globe fades only a little: the cards come up over its foot (Mark: less fade on show).
            LinearGradient(stops: showsOwn ? [.init(color: Brand.paper.opacity(0), location: 0), .init(color: Brand.paper, location: 0.85)]
                                           : [.init(color: Brand.paper.opacity(0), location: 0), .init(color: Brand.paper, location: 0.75)],
                           startPoint: .top, endPoint: .bottom)
                .frame(height: showsOwn ? 120 : (topInset + 360) * 0.24)
                .allowsHitTesting(false)
        }
    }

    /// Your real photo in a plain circle; without one, your initial on a quiet disc.
    private var profileFace: some View {
        let name = store.me?.name.isEmpty == false ? store.me!.name : (Guest.on ? "Gast" : "Mark")
        return Avatar(userId: store.me?.id, hasAvatar: store.me?.hasAvatar ?? false, initial: String(name.prefix(1)),
                      color: Brand.raised, ink: Brand.accent, size: 42, person: Guest.on && !store.live)
    }

    @ViewBuilder private var content: some View {
        if let error = store.error {
            // A failed reload says so, with a way to try again; the last trips stay on screen.
            RetryBar(text: error) { Task { await store.load() } }
                .padding(.bottom, 12)
                .transition(.opacity.combined(with: .move(edge: .top)))
        }
        if showsOwn {
        HStack(alignment: .center) {
            Text("Reizen").font(.outfit(32, 650)).tracking(-0.6).foregroundStyle(Brand.ink)
            Spacer()
            // A guest has nothing of its own on this phone, so nothing to start.
            Button { newTrip = true } label: {
                Label("Nieuwe reis", systemImage: "plus").font(.outfit(15, 600))
            }
            .buttonStyle(.borderedProminent)
            .controlSize(.large)
        }
        .padding(.top, 4)
        .arrive(0)
        }

        let coming = showsOwn ? store.coming : []
        if !coming.isEmpty {
            SectionTitle(text: "Aankomend & onderweg").padding(.top, 22).padding(.bottom, 12).arrive(1)
            VStack(spacing: 0) {
                ForEach(Array(coming.enumerated()), id: \.element.id) { i, trip in
                    // Big by default; "Klein" from its menu makes it a row like the trips below.
                    let big = sizes.big(trip.id, autoBig: true)
                    SizeMorph(big: big, rowTop: 22, rowBottom: 22) {
                        NavigationLink(value: trip.id) { NextTripCard(trip: trip) }
                            .buttonStyle(PressStyle())
                            .matchedTransitionSource(id: trip.id, in: zoom) { $0.clipShape(.rect(cornerRadius: 30)) }
                            .overlay(alignment: .topTrailing) { cardMenu(trip).padding(14) }
                    } row: {
                        TripRow(trip: trip, top: 22, bottom: 22, zoom: zoom) { rowMenu(trip) }
                    }
                    .padding(.top, i == 0 ? 0 : 10)
                    .arrive(2 + i)
                }
            }
        }

        // A guest only follows: that is the whole page. The way to an account is in Instellingen.
        if !showsOwn {
            nowSection
            followedSection(after: 0)
        }

        if showsOwn {
        Picker("Welke reizen", selection: $tab.animation(.calm)) {
            Text("Afgelopen reizen  \(store.past.count)").tag(0)
            Text("Gedeeld  \(store.shared + follows.trips.count)").tag(1)
        }
        .pickerStyle(.segmented)
        .controlSize(.large)
        .padding(.top, 26)
        .arrive(3)
        .sensoryFeedback(.selection, trigger: tab)

        Group {
            if tab == 0 { tripList(store.past, empty: "Nog geen afgelopen reizen.") }
            else {
                // Followed trips first, then the ones shared with the account.
                VStack(alignment: .leading, spacing: 0) {
                    followedSection(after: 0)
                    tripList(store.sharedTrips, empty: follows.trips.isEmpty ? "Nog niets met je gedeeld. Een reis die iemand met je deelt, staat hier vanzelf." : "")
                }
            }
        }
        // Slides sideways, in the direction of the tab that was chosen.
        .transition(.push(from: tab == 1 ? .trailing : .leading))
        .padding(.bottom, 24)
        .sheet(item: $deleting) { DeleteTripSheet(trip: $0) }
        .alert("Reis verlaten?", isPresented: Binding(get: { leaving != nil }, set: { if !$0 { leaving = nil } }), presenting: leaving) { trip in
            Button("Annuleren", role: .cancel) {}
            Button("Verlaten", role: .destructive) {
                Task {
                    try? await Remote.leaveTrip(trip, me: store.me?.id ?? "")
                    CardSizes.shared.set(trip.id, nil)
                    await store.load()
                }
            }
        } message: { trip in
            Text("Je verlaat \u{201C}\(trip.title)\u{201D}. Je kunt er altijd opnieuw op gezet worden.")
        }
        }
    }

    /// "Nu onderweg": every followed trip that is on today as a big card, like your own trip under way (Mark: the photo
    /// rows were too much). None on, no section. The same rules as Android's FollowNowCard.
    @ViewBuilder private var nowSection: some View {
        let today = PlannerRemote.isoDay(Today.date)
        let lines: [FollowNowLine] = follows.trips.compactMap { trip in
            guard let key = trip.followKey, let r = follows.record(key), !r.gone, let start = r.startDate, let end = r.endDate,
                  let day = FollowNow.day(start: start, end: end, today: today) else { return nil }
            return FollowNowLine(trip: trip, record: r, place: FollowNow.place(r.stops ?? [], today: today), day: day)
        }
        if !lines.isEmpty {
            VStack(alignment: .leading, spacing: 0) {
                SectionTitle(text: "Nu onderweg").padding(.top, 6).padding(.bottom, 12)
                ForEach(Array(lines.enumerated()), id: \.element.trip.id) { i, line in
                    NavigationLink(value: line.trip.id) { FollowNowCard(line: line) }
                        .buttonStyle(PressStyle())
                        .padding(.top, i == 0 ? 0 : 10)
                }
            }
            .padding(.top, 6)
            .transition(.opacity)
        }
    }

    /// Your own trips are there: signed in, or the examples. A guest only follows.
    private var showsOwn: Bool { store.live || !Guest.on }

    /// "Gevolgd": the trips followed from a link, the newest first, right after the trips to come. Beside the title
    /// the small button to paste another link. A guest without any sees what this is for.
    @ViewBuilder private func followedSection(after count: Int) -> some View {
        let list = follows.trips
        if !list.isEmpty || store.live || Guest.on {
            let isBig: (Trip) -> Bool = { sizes.big($0.id, autoBig: false) }
            VStack(alignment: .leading, spacing: 0) {
                HStack(alignment: .center) {
                    SectionTitle(text: "Gevolgd")
                    Spacer()
                    Button { FollowFlow.shared.present() } label: {
                        Label("Reis volgen", systemImage: "plus").font(.outfit(14, 600))
                            .foregroundStyle(.white)
                            .padding(.horizontal, 16)
                            .frame(minHeight: 40)
                            .background(Brand.accent, in: .capsule)
                            .contentShape(.capsule)
                    }
                    // The brand orange, not a second button: following is what this row is for (Mark).
                    .buttonStyle(.plain)
                }
                .padding(.top, showsOwn ? 14 : 22)
                .padding(.bottom, 12)
                if list.isEmpty && !showsOwn {
                    FollowEmpty().transition(.opacity)
                } else if list.isEmpty {
                    // With an account the row stays quiet until something is followed; the button beside the title is the way in.
                    Text("Volg reizen die met je gedeeld zijn, zonder account.")
                        .font(.inter(14, 500))
                        .foregroundStyle(Brand.inkSoft)
                        .transition(.opacity)
                } else {
                    VStack(spacing: 0) {
                        ForEach(Array(list.enumerated()), id: \.element.id) { k, trip in
                            item(trip, big: isBig(trip), prev: k > 0 ? isBig(list[k - 1]) : nil, next: k < list.count - 1 ? isBig(list[k + 1]) : nil)
                                .transition(.opacity.combined(with: .scale(scale: 0.96)))
                        }
                    }
                }
            }
            .animation(.calm, value: list.map(\.id))
            .transition(.opacity)
            .padding(.bottom, showsOwn ? 6 : 24)
        }
    }

    /// The trips of a tab, each big or as a row: its own choice from the menu, else the default from Weergave
    /// (Automatisch: the latest one big, the rest rows). Rows next to each other join into one slab, and a size
    /// change turns the card into a row (or back) in place while the trips around it slide along.
    @ViewBuilder private func tripList(_ list: [Trip], empty: String) -> some View {
        let first = list.first
        let isBig: (Trip) -> Bool = { sizes.big($0.id, autoBig: $0.id == first?.id) }
        VStack(alignment: .leading, spacing: 0) {
            if list.isEmpty && !empty.isEmpty {
                Text(empty)
                    .font(.inter(15, 500))
                    .foregroundStyle(Brand.inkSoft)
                    .frame(maxWidth: .infinity, alignment: .leading)
                    .padding(18)
                    .background(Brand.raised, in: .rect(cornerRadius: 22))
                    .padding(.top, 14)
            }
            let firstBig = first.map(isBig) ?? false
            let rest = Array(list.dropFirst())
            // The first trip always sits in this slot, big or as a row, so switching its size morphs in place (one
            // element, no fresh view) and its entrance never plays again. As a row its year stands above it and the
            // other trips of that year join under it.
            let joins = !firstBig && first != nil && rest.first?.year == first?.year
            if let first {
                if !firstBig {
                    SectionTitle(text: first.year, small: true).padding(.top, 20).padding(.bottom, 8).padding(.leading, 4)
                        .id("years")
                        .transition(.opacity)
                }
                item(first, big: firstBig, prev: nil, next: joins ? rest.first.map(isBig) : nil)
                    .padding(.top, firstBig ? 14 : 0)
                    .arrive(4)
            }
            let years = rest.map(\.year).reduce(into: [String]()) { if !$0.contains($1) { $0.append($1) } }
            ForEach(Array(years.enumerated()), id: \.element) { i, year in
                let trips = rest.filter { $0.year == year }
                let continues = i == 0 && joins
                if !continues {
                    SectionTitle(text: year, small: true).padding(.top, 20).padding(.bottom, 8).padding(.leading, 4)
                        .id(i == 0 && firstBig ? "years" : year)
                        .transition(.opacity)
                }
                VStack(spacing: 0) {
                    ForEach(Array(trips.enumerated()), id: \.element.id) { k, trip in
                        item(trip, big: isBig(trip), prev: k > 0 ? isBig(trips[k - 1]) : (continues ? false : nil),
                             next: k < trips.count - 1 ? isBig(trips[k + 1]) : nil)
                    }
                }
                .arrive(5 + i)
            }
        }
    }

    /// One trip in a list: a big card, or a row whose corners join the rows beside it.
    @ViewBuilder private func item(_ trip: Trip, big: Bool, prev: Bool?, next: Bool?) -> some View {
        let top: CGFloat = prev == false ? 6 : 22, bottom: CGFloat = next == false ? 6 : 22
        SizeMorph(big: big, rowTop: top, rowBottom: bottom) {
            NavigationLink(value: trip.id) { BigTripCard(trip: trip) }
                .buttonStyle(PressStyle())
                .matchedTransitionSource(id: trip.id, in: zoom) { $0.clipShape(.rect(cornerRadius: 30)) }
                .overlay(alignment: .topTrailing) { cardMenu(trip).padding(12) }
        } row: {
            TripRow(trip: trip, top: top, bottom: bottom, zoom: zoom) { rowMenu(trip) }
        }
        .padding(.top, prev == nil ? 0 : (big || prev == true ? 10 : 3))
    }

    private func tripMenu<L: View>(_ trip: Trip, @ViewBuilder label: () -> L) -> TripMenu<L> {
        TripMenu(trip: trip, onRename: { Panels.shared.renaming = trip }, onDelete: { deleting = trip }, onLeave: { leaving = trip }, onUnfollow: {
            guard let key = trip.followKey else { return }
            // At once and without asking: opening the link again brings it back.
            withAnimation(.calm) { follows.remove(key) }
        }, label: label)
    }

    /// The ⋯ on a card with a photo or colour behind it: a real glass button. The system menu morphs out of that
    /// glass and back into it, so the button never stays behind the open menu as a second circle.
    private func cardMenu(_ trip: Trip) -> some View {
        tripMenu(trip) {
            Image(systemName: "ellipsis")
                .font(.system(size: 15, weight: .semibold))
                .foregroundStyle(Brand.ink)
                .frame(width: 25, height: 25)
        }
        .buttonStyle(.glass)
        .buttonBorderShape(.circle)
        // 40 pt across, as the ⋯ on Android's cards (the large size made a circle far too big for the card).
        .controlSize(.regular)
    }

    /// The ⋯ at the end of a row, quiet in the row's own tone: just the dots, no circle or fill behind them.
    private func rowMenu(_ trip: Trip) -> some View {
        tripMenu(trip) {
            Image(systemName: "ellipsis")
                .font(.system(size: 17, weight: .semibold))
                .foregroundStyle(Brand.inkSoft)
                .frame(width: 44, height: 44)
                .contentShape(.circle)
        }
        .menuStyle(.button)
        .buttonStyle(.borderless)
    }
}

/// A trip that is a big card or a row, switching as one element that changes size, as Android's homepage: the
/// shape grows or shrinks from the top with its corners easing between the card's and the row's, the card and the
/// row cross-fade inside it, and the trips below slide along in one direction. Critically damped (Apple's smooth
/// spring), so nothing goes past its place and back. The hidden one is only there while it changes, so a row never
/// loads a big cover. Driven by `big` itself, so a new default from Weergave switches the same way as the menu.
struct SizeMorph<Card: View, Row: View>: View {
    let big: Bool
    var rowTop: CGFloat = 22
    var rowBottom: CGFloat = 22
    @ViewBuilder let card: () -> Card
    @ViewBuilder let row: () -> Row
    /// What shows; follows `big` with the animation.
    @State private var shownBig: Bool
    /// Both are laid out while it changes, each at its own height.
    @State private var both = false
    @State private var cardHeight: CGFloat?
    @State private var rowHeight: CGFloat?
    @State private var run = 0

    init(big: Bool, rowTop: CGFloat = 22, rowBottom: CGFloat = 22, @ViewBuilder card: @escaping () -> Card, @ViewBuilder row: @escaping () -> Row) {
        self.big = big
        self.rowTop = rowTop
        self.rowBottom = rowBottom
        self.card = card
        self.row = row
        _shownBig = State(initialValue: big)
    }

    var body: some View {
        let height = both ? (shownBig ? cardHeight : rowHeight) : nil
        let radius: (CGFloat, CGFloat) = shownBig ? (30, 30) : (rowTop, rowBottom)
        ZStack(alignment: .top) {
            if shownBig || both {
                card()
                    .fixedSize(horizontal: false, vertical: true)
                    .onGeometryChange(for: CGFloat.self) { $0.size.height } action: { cardHeight = $0 }
                    .opacity(shownBig ? 1 : 0)
                    .allowsHitTesting(shownBig)
            }
            if !shownBig || both {
                row()
                    .fixedSize(horizontal: false, vertical: true)
                    .onGeometryChange(for: CGFloat.self) { $0.size.height } action: { rowHeight = $0 }
                    .opacity(shownBig ? 0 : 1)
                    .allowsHitTesting(!shownBig)
            }
        }
        .frame(height: height, alignment: .top)
        .clipShape(UnevenRoundedRectangle(topLeadingRadius: radius.0, bottomLeadingRadius: radius.1, bottomTrailingRadius: radius.1,
                                          topTrailingRadius: radius.0, style: .continuous))
        .onChange(of: big) { _, now in
            guard now != shownBig || both else { return }
            run += 1
            let mine = run
            // First lay the other one out, hidden, at the old height; one beat later grow or shrink to it.
            var quiet = Transaction()
            quiet.disablesAnimations = true
            withTransaction(quiet) { both = true }
            DispatchQueue.main.async {
                withAnimation(.smooth(duration: 0.45)) {
                    shownBig = now
                } completion: {
                    guard mine == run else { return }
                    withTransaction(quiet) { both = false }
                }
            }
        }
    }
}

struct SectionTitle: View {
    let text: String
    var small = false
    var body: some View {
        Text(text)
            .font(.outfit(small ? 15 : 21, 600))
            .tracking(small ? 0 : -0.2)
            .foregroundStyle(small ? Brand.inkSoft : Brand.ink)
    }
}

/// White text on a soft white capsule, for cards with colour or a photo behind them.
struct CardChip: View {
    let text: String
    var body: some View {
        Text(text)
            .font(.inter(12.5, 600))
            .foregroundStyle(.white)
            .lineLimit(1)
            .fixedSize()
            .padding(.horizontal, 11)
            .padding(.vertical, 6)
            .background(.white.opacity(0.18), in: .capsule)
    }
}

/// The people of a trip as overlapping faces, their real photos when they have one,
/// two faces and then "+n" for the rest.
struct FaceStack: View {
    let people: [Person]
    let extra: Int
    var ring: Color
    var size: CGFloat = 32
    var max = 2
    var extraFill: Color = .white.opacity(0.92)
    var extraInk: Color = Color(hex: 0x1B2530)

    var body: some View {
        let faces = Array(people.prefix(max))
        let rest = Swift.max(0, people.count - faces.count) + extra
        HStack(spacing: -size * 0.34) {
            ForEach(Array(faces.enumerated()), id: \.offset) { _, p in
                Avatar(userId: p.userId, hasAvatar: p.hasAvatar, initial: p.initial, color: p.color, size: size - 4)
                    .padding(2)
                    .background(ring, in: .circle)
            }
            if rest > 0 {
                Text("+\(rest)")
                    .font(.outfit(size * 0.36, 700))
                    .foregroundStyle(extraInk)
                    .frame(width: size - 4, height: size - 4)
                    .background(extraFill, in: .circle)
                    .padding(2)
                    .background(ring, in: .circle)
            }
        }
        .accessibilityElement(children: .ignore)
        .accessibilityLabel("\(people.count + extra) reizigers")
    }
}

/// The next trip: its colour edge to edge, the days left as a big number.
struct NextTripCard: View {
    let trip: Trip
    @State private var tone: Color?

    var body: some View {
        let deep = trip.color.mix(with: Color(hex: 0x1B2440), by: 0.55)
        ZStack(alignment: .topLeading) {
            if trip.coverId != nil {
                // A real cover photo behind the countdown, darkened so the white reads.
                CoverView(trip: trip, size: "preview")
                LinearGradient(colors: [.black.opacity(0.25), .black.opacity(0.6)], startPoint: .top, endPoint: .bottom)
            } else {
                LinearGradient(colors: [trip.color, deep], startPoint: .topLeading, endPoint: .bottomTrailing)
                CompassLogo(size: 170, color: .white, lineWidth: 1.3)
                    .rotationEffect(.degrees(-12))
                    .opacity(0.16)
                    .offset(x: 46, y: -22)
                    .frame(maxWidth: .infinity, maxHeight: .infinity, alignment: .topTrailing)
            }
            VStack(alignment: .leading, spacing: 0) {
                // Before the trip the days left; during it, which day of how many: "3e dag van 8".
                let left = trip.startsInDays
                let today = min(max((trip.start ?? trip.firstDay).map { (Format.calendar.dateComponents([.day], from: $0, to: Date()).day ?? 0) + 1 } ?? 1, 1), trip.days)
                // During it "3 / van de 5 dagen / onderweg" (Mark: "3e dag" never stood well), as on Android. Before it
                // the days left.
                // Close to the number: its digits keep some room on their right already (Mark).
                HStack(alignment: .lastTextBaseline, spacing: 4) {
                    // Big, its digits' top on the top of the ⋯ button (the font's room above them pulled away), as on Android.
                    Text(left.map { "\($0)" } ?? "\(today)")
                        .font(.outfit(76, 800))
                        .tracking(-1.8)
                        .foregroundStyle(.white)
                    // Close together, and "tot vertrek" on the number's baseline (lastTextBaseline), as on Android.
                    VStack(alignment: .leading, spacing: -5) {
                        Text(left == nil ? (trip.days == 1 ? "van 1 dag" : "van de \(trip.days) dagen") : left == 1 ? "dag" : "dagen").font(.outfit(17, 600)).foregroundStyle(.white)
                        Text(left == nil ? "onderweg" : "tot vertrek").font(.inter(13, 500)).foregroundStyle(.white.opacity(0.8))
                    }
                }
                .padding(.top, -14)
                Text(trip.title)
                    .font(.outfit(25, 600))
                    .tracking(-0.4)
                    .foregroundStyle(.white)
                    .lineLimit(2)
                    .padding(.top, 22)
                HStack(spacing: 6) {
                    CardChip(text: "\(Format.shortMonth(trip.month)) \(trip.year)")
                    CardChip(text: Format.days(trip.days))
                    Spacer(minLength: 8)
                    FaceStack(people: trip.people, extra: trip.extraPeople, ring: lightRing(tone ?? trip.color))
                }
                .padding(.top, 10)
            }
            .padding(20)
        }
        .clipShape(.rect(cornerRadius: 30))
        .contentShape(.rect(cornerRadius: 30))
            // The cover's own colour, for the light ring round the faces.
            .task(id: trip.coverId) { if let id = trip.coverId { tone = await ImageLoader.shared.tone(id) } }
    }
}

/// A trip shown big: its photo edge to edge, the name and facts on it.
struct BigTripCard: View {
    let trip: Trip
    @State private var tone: Color?

    var body: some View {
        Color.clear
            .aspectRatio(16 / 11, contentMode: .fit)
            .overlay { CoverView(trip: trip, size: "preview") }
            .overlay {
                LinearGradient(stops: [.init(color: .clear, location: 0.35), .init(color: Color(hex: 0x10151B, alpha: 0.75), location: 1)], startPoint: .top, endPoint: .bottom)
            }
            .overlay(alignment: .bottomLeading) {
                VStack(alignment: .leading, spacing: 10) {
                    Text(trip.title).font(.outfit(26, 600)).tracking(-0.4).foregroundStyle(.white).lineLimit(2)
                    HStack(spacing: 6) {
                        if trip.followGone { CardChip(text: "Deze link werkt niet meer") }
                        CardChip(text: "\(Format.shortMonth(trip.month)) \(trip.year)")
                        CardChip(text: Format.days(trip.days))
                        if let km = trip.km { CardChip(text: Format.km(km)) }
                        Spacer(minLength: 8)
                        FollowBadge(trip: trip)
                        FaceStack(people: trip.people, extra: trip.extraPeople, ring: lightRing(tone ?? trip.color))
                    }
                }
                .padding(20)
            }
            .clipShape(.rect(cornerRadius: 30))
            .contentShape(.rect(cornerRadius: 30))
            // The cover's own colour, for the light ring round the faces.
            .task(id: trip.coverId) { if let id = trip.coverId { tone = await ImageLoader.shared.tone(id) } }
    }
}

/// A trip as a row: its cover small, the name and facts, its ⋯ beside it (never inside the link, so the menu
/// opens from the dots). The corners join the rows above and below into one slab.
struct TripRow<M: View>: View {
    let trip: Trip
    var top: CGFloat = 22
    var bottom: CGFloat = 22
    let zoom: Namespace.ID
    @ViewBuilder let menu: M

    var body: some View {
        CoverTone(trip: trip) { tone in
            HStack(spacing: 0) {
                NavigationLink(value: trip.id) {
                    HStack(spacing: 14) {
                        CoverView(trip: trip)
                            .frame(width: 60, height: 60)
                            .clipShape(.rect(cornerRadius: 14))
                        VStack(alignment: .leading, spacing: 3) {
                            Text(trip.title).font(.outfit(17, 600)).foregroundStyle(Brand.ink).lineLimit(2)
                            Text(subtitle).font(.inter(13, 500)).foregroundStyle(Brand.inkSoft).lineLimit(1)
                        }
                        Spacer(minLength: 0)
                        FollowBadge(trip: trip)
                    }
                    .padding(.vertical, 10)
                    .padding(.leading, 10)
                    .contentShape(.rect)
                }
                .buttonStyle(PressStyle(scale: 0.98))
                .matchedTransitionSource(id: trip.id, in: zoom) { $0.clipShape(.rect(cornerRadius: 14)) }
                menu.padding(.trailing, 6)
            }
            .background { ZStack { Brand.raised; Vibe.flat(tone).opacity(0.16) } }
            .clipShape(UnevenRoundedRectangle(topLeadingRadius: top, bottomLeadingRadius: bottom, bottomTrailingRadius: bottom, topTrailingRadius: top))
        }
    }

    private var subtitle: String {
        if trip.followGone { return "Deze link werkt niet meer" }
        // The month in full, as on Android; a line too long for the row ends in an ellipsis.
        var parts = ["\(trip.month) \(trip.year)", Format.days(trip.days)]
        if let km = trip.km { parts.append(Format.km(km)) }
        return parts.joined(separator: " · ")
    }
}

/// "3 nieuw" on a followed trip's card: photos that came after it was last opened.
struct FollowBadge: View {
    let trip: Trip
    var body: some View {
        Group { badge }.animation(.calm, value: trip.followNew)
    }

    @ViewBuilder private var badge: some View {
        if trip.followNew > 0 {
            Text("\(trip.followNew) nieuw")
                .font(.inter(12.5, 650))
                .foregroundStyle(.white)
                .lineLimit(1)
                .fixedSize()
                .padding(.horizontal, 10)
                .padding(.vertical, 5)
                .background(Brand.accent, in: .capsule)
                .padding(.trailing, 4)
                .transition(.scale(scale: 0.8).combined(with: .opacity))
                .accessibilityLabel("\(trip.followNew) nieuwe foto's")
        }
    }
}

/// A run of trips as one grouped slab of rows, as iOS lists them.
struct TripGroup<M: View>: View {
    let trips: [Trip]
    let zoom: Namespace.ID
    let menu: (Trip) -> M

    var body: some View {
        VStack(spacing: 3) {
            ForEach(Array(trips.enumerated()), id: \.element.id) { i, trip in
                TripRow(trip: trip, top: i == 0 ? 22 : 6, bottom: i == trips.count - 1 ? 22 : 6, zoom: zoom) {
                    menu(trip).frame(width: 44, height: 44)
                }
            }
        }
    }
}

/// The ring round faces on a card: the cover's own colour as the globe draws a line in it on a dark sphere, light and
/// full of colour (Mark: the dark ring sank into the photo, the pale tint was too light; it has to belong to the cover),
/// as on Android. Without a cover photo it is exactly the colour of the trip's line.
func lightRing(_ c: Color) -> Color {
    Geo.legible(c, dark: true)
}

/// One followed trip that is on today: the trip, what is kept of it, where they are and which day it is.
struct FollowNowLine {
    let trip: Trip
    let record: FollowRecord
    let place: FollowNow.Place?
    let day: (day: Int, of: Int)
}

/// A followed trip under way, as the big card of your own trip under way (NextTripCard): the cover edge to edge
/// under a shade, which day it is as the big number, who is where now (the place chosen as on the share page), the
/// trip's name, the month and the photo count, and the three newest photos as small circles in the corner.
struct FollowNowCard: View {
    let line: FollowNowLine
    @State private var tone: Color?

    /// Darker at the top for the number and at the foot for the name, lighter between (as Android's CardShade).
    private static let shade = LinearGradient(stops: [
        .init(color: .black.opacity(0.46), location: 0), .init(color: .black.opacity(0.24), location: 0.45), .init(color: .black.opacity(0.72), location: 1),
    ], startPoint: .top, endPoint: .bottom)

    var body: some View {
        let trip = line.trip, r = line.record, place = line.place
        let who = trip.members.first { $0.role == "OWNER" }?.name ?? r.ownerName
        let headline: String = {
            guard let place else { return trip.title }
            if let who, !who.isEmpty { return "\(who) is nu in \(place.name)" }
            return "Nu in \(place.name)"
        }()
        let count = r.knownCount ?? 0
        ZStack(alignment: .topLeading) {
            CoverView(trip: trip, size: "preview")
            Self.shade
            VStack(alignment: .leading, spacing: 0) {
                // Which day it is, big: "5" with "van de 11 dagen" and "onderweg" beside it, as the countdown on your own card.
                HStack(alignment: .lastTextBaseline, spacing: 4) {
                    Text("\(line.day.day)")
                        .font(.outfit(76, 800))
                        .tracking(-1.8)
                        .foregroundStyle(.white)
                    VStack(alignment: .leading, spacing: -5) {
                        Text(line.day.of == 1 ? "van 1 dag" : "van de \(line.day.of) dagen").font(.outfit(17, 600)).foregroundStyle(.white)
                        Text("onderweg").font(.inter(13, 500)).foregroundStyle(.white.opacity(0.8))
                    }
                }
                .padding(.top, -14)
                Text(headline)
                    .font(.outfit(25, 600))
                    .tracking(-0.4)
                    .foregroundStyle(.white)
                    .lineLimit(2)
                    .padding(.top, 22)
                if place != nil {
                    Text(trip.title)
                        .font(.inter(14, 500))
                        .foregroundStyle(.white.opacity(0.85))
                        .lineLimit(1)
                        .padding(.top, 2)
                }
                HStack(spacing: 6) {
                    CardChip(text: "\(Format.shortMonth(trip.month)) \(trip.year)")
                    if count > 0 { CardChip(text: count == 1 ? "1 foto" : "\(count) foto's") }
                    Spacer(minLength: 8)
                    PhotoStack(ids: (r.recent ?? []).prefix(3).map { FollowLogic.mediaId(r.key, $0.id) }, ring: lightRing(tone ?? trip.color))
                }
                .padding(.top, 10)
            }
            .padding(20)
        }
        .clipShape(.rect(cornerRadius: 30))
        .contentShape(.rect(cornerRadius: 30))
        // The cover's own colour, for the light ring round the small photos.
        .task(id: trip.coverId) { if let id = trip.coverId { tone = await ImageLoader.shared.tone(id) } }
    }
}

/// The newest photos of a followed trip as small round photos overlapping, where your own card shows the faces.
struct PhotoStack: View {
    let ids: [String]
    var ring: Color
    var size: CGFloat = 34
    var step: CGFloat = 22

    var body: some View {
        if !ids.isEmpty {
            ZStack(alignment: .leading) {
                // The newest on top, at the end.
                ForEach(Array(ids.reversed().enumerated()), id: \.offset) { i, id in
                    RemotePhoto(id: id)
                        .frame(width: size - 4, height: size - 4)
                        .clipShape(.circle)
                        .padding(2)
                        .background(ring, in: .circle)
                        .offset(x: step * CGFloat(i))
                }
            }
            .frame(width: size + step * CGFloat(ids.count - 1), height: size, alignment: .leading)
            .accessibilityHidden(true)
        }
    }
}

/// Something could not be read: what went wrong in one line, and Opnieuw. On the homepage over the last trips, on a
/// trip's page instead of stops that are not there.
struct RetryBar: View {
    let text: String
    let action: () -> Void

    var body: some View {
        HStack(spacing: 10) {
            Image(systemName: "wifi.exclamationmark").foregroundStyle(Brand.inkSoft)
            Text(text).font(.inter(14, 500)).foregroundStyle(Brand.ink).lineLimit(2)
            Spacer(minLength: 6)
            // What the card is for, so the main orange: the quiet beige hardly stood off the card (Mark).
            Button(action: action) {
                Text("Opnieuw").font(.outfit(15, 600)).lineLimit(1).padding(.horizontal, 4)
            }
            .buttonStyle(.borderedProminent)
            .buttonBorderShape(.capsule)
            .tint(Brand.accent)
            .fixedSize(horizontal: true, vertical: false)
        }
        .padding(12)
        .background(Brand.raised, in: .rect(cornerRadius: 18))
    }
}
