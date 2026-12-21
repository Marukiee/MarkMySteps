import SwiftUI
import UIKit
import UserNotifications

@main
struct MarkMyStepsApp: App {
    init() {
        Fonts.register()
        // Navigation titles in the brand font; the bars themselves stay the system's glass.
        UINavigationBar.appearance().largeTitleTextAttributes = [.font: Fonts.ui("Outfit", 34, 680)]
        UINavigationBar.appearance().titleTextAttributes = [.font: Fonts.ui("Outfit", 17, 620)]
        // The chosen segment as a warm accent pill with white text, as Android's connected buttons: never a white
        // segment on the light beige.
        // Plain UIColors with the asset's values: reading the asset catalog this early made SwiftUI lose the app's
        // accent colour (everything turned system blue).
        let segments = UISegmentedControl.appearance()
        segments.selectedSegmentTintColor = UIColor.lightDark(0xE8613C, 0xF0714D)
        segments.setTitleTextAttributes([.foregroundColor: UIColor.white, .font: Fonts.ui("Inter", 14, 620)], for: .selected)
        segments.setTitleTextAttributes([.foregroundColor: UIColor.lightDark(0x1B2530, 0xEEF1F4),
                                         .font: Fonts.ui("Inter", 14, 520)], for: .normal)
        // A tap on the notification of a followed trip opens it.
        UNUserNotificationCenter.current().delegate = FollowNotificationDelegate.shared
    }

    var body: some Scene {
        WindowGroup {
            RootView()
        }
        // The notifications check iOS runs now and then, also with the app closed.
        .backgroundTask(.appRefresh(Notices.task)) {
            await Notices.check()
            await MainActor.run { Notices.schedule() }
        }
    }
}

/// Launch arguments for tests and screenshots, e.g. `-page planner -trip georgia -theme dark -shot YES`.
/// They land in UserDefaults' argument domain, so they never stick.
enum Launch {
    /// Release builds never read launch arguments: every hook below is nil or false there.
    private static func string(_ key: String) -> String? {
        #if DEBUG
        UserDefaults.standard.string(forKey: key)
        #else
        nil
        #endif
    }
    private static func bool(_ key: String) -> Bool {
        #if DEBUG
        UserDefaults.standard.bool(forKey: key)
        #else
        false
        #endif
    }
    /// trips, trip, planner, travellers, settings, login
    static let page = string("page")
    static let trip = string("trip")
    /// A settings page to open, by its title in lower case, e.g. "weergave".
    static let section = string("section")
    /// An anchor to scroll to once the page shows: days, planner, add, years.
    static let scroll = string("scroll")
    /// The login step to show: "code" for the authenticator step.
    static let step = string("step")
    /// Skip entrance animations, so screenshots are stable.
    static let shot = bool("shot")
    /// Open the photo viewer or the full map on the trip page.
    static let photo = bool("photo")
    static let map = bool("map")
    /// The km page (ReachView): `-page reach` opens it on the trip; `-reachKm 100000` pretends the trip was that long.
    static var reachKm: Int? {
        #if DEBUG
        let km = UserDefaults.standard.integer(forKey: "reachKm")
        return km > 0 ? km : nil
        #else
        return nil
        #endif
    }
    /// Open a friend's page on Reizigers.
    static let friend = string("friend")
    /// Screenshots only: the trip menu acts as on your own server trip (Hernoemen, Verwijderen) on a demo trip.
    /// Nothing can be sent: a demo trip has no server id, and every trip call stops on that.
    static let menuPreview = bool("menuPreview")
    /// Screenshots only: the invitations sheet with your own trips on it. Nothing is sent from it.
    static let invitePreview = bool("invitePreview")
}

enum AppTab: Hashable {
    case trips, travellers, settings
}

struct RootView: View {
    @State private var store = Store.shared
    /// light, dark or system; a `-theme` launch argument overrides it for that run.
    @AppStorage("theme") private var theme = "system"
    @State private var signedOut: Bool
    /// A new account still waiting for the server's admin: the waiting page, never the trips.
    @State private var pending: Bool
    @State private var loginRegister = false
    /// A new one at every sign out: the tabs after it start fresh, on Reizen, never on the page you signed out from.
    @State private var session = 0
    @State private var flow = FollowFlow.shared
    @State private var follows = FollowStore.shared
    @Environment(\.scenePhase) private var phase
    @State private var wasAway = false
    /// The iPhone's text size: the fonts are made at a size (`Fonts.ui`), so a new text size builds the pages anew.
    @Environment(\.dynamicTypeSize) private var typeSize

    init() {
        let page = Launch.page
        // A guest (no account, only followed trips) goes straight to the homepage.
        _signedOut = State(initialValue: page == "login" || page == "register" || (page == nil && !Api.shared.signedIn && !Guest.on))
        _pending = State(initialValue: page == "pending" || (page == nil && Api.shared.pending))
    }

    var body: some View {
        ZStack {
            if signedOut {
                LoginView(
                    startsOnRegister: loginRegister,
                    notice: store.sessionExpired ? "Je sessie is verlopen. Log opnieuw in." : nil,
                    onDone: {
                        Guest.on = false
                        store.sessionExpired = false
                        withAnimation(.smooth(duration: 0.45)) { signedOut = false }
                        Task { await store.load() }
                    },
                    onGuest: {
                        store.sessionExpired = false
                        store.enterGuest()
                        withAnimation(.smooth(duration: 0.45)) { signedOut = false }
                    },
                    onPending: {
                        Guest.on = false
                        withAnimation(.smooth(duration: 0.45)) { pending = true; signedOut = false }
                    }
                )
                .transition(.opacity.combined(with: .scale(scale: 1.04)))
            } else if pending {
                PendingView(onApproved: {
                    withAnimation(.smooth(duration: 0.45)) { pending = false }
                    Task { await store.load() }
                }, onSignOut: {
                    store.signOut()
                    withAnimation(.smooth(duration: 0.45)) { pending = false; signedOut = true }
                }, preview: Launch.page == "pending")
                .transition(.opacity)
            } else {
                MainTabs(onSignIn: {
                    // A guest has no account to sign out of; what still waits is for the one whose session ended.
                    store.signOut(keepTracking: Guest.on)
                    loginRegister = false
                    withAnimation(.smooth(duration: 0.45)) { signedOut = true }
                }, onRegister: {
                    // Leaving guest mode for the login page on Account maken; the follows stay.
                    store.signOut(keepTracking: Guest.on)
                    loginRegister = true
                    withAnimation(.smooth(duration: 0.45)) { signedOut = true }
                })
                .id(session)
                .transition(.opacity.combined(with: .scale(scale: 0.96)))
            }
        }
        .id(typeSize)
        // System text and symbols stop growing where the app's own fonts do.
        .dynamicTypeSize(...DynamicTypeSize.xxxLarge)
        // Rename, follow and a followed trip's password: a small panel above the keyboard, over the tab bar too.
        .overlay { PanelLayer(flow: flow).dynamicTypeSize(...DynamicTypeSize.xxxLarge) }
        .environment(store)
        .environment(follows)
        .tint(Brand.accent)
        // Following a trip: the offer when a link was copied, the question about notifications. The paste panel
        // itself is in the PanelLayer above.
        .sheet(isPresented: $flow.clipOffer, onDismiss: { flow.dismissClipboard() }) { FollowClipboardSheet(flow: flow) }
        .alert("Melding bij nieuwe foto's", isPresented: $flow.askNotify) {
            // One button and no way out, as Apple wants: the choice itself is iOS's own question.
            Button("Verder") { flow.allowNotify() }
        } message: {
            Text("De app kan het laten weten als er nieuwe foto's op de reis staan. iOS vraagt je zo om toestemming.")
        }
        .onOpenURL { url in handle(url) }
        .onContinueUserActivity(NSUserActivityTypeBrowsingWeb) { activity in
            if let url = activity.webpageURL { handle(url) }
        }
        // A followed trip was opened (a link, a notification): from the login page that means as a guest.
        .onChange(of: follows.openRequest, initial: true) { _, id in
            guard id != nil, signedOut, !pending else { return }
            store.enterGuest()
            withAnimation(.smooth(duration: 0.45)) { signedOut = false }
        }
        .preferredColorScheme(theme == "light" ? .light : theme == "dark" ? .dark : nil)
        .task {
            await store.load()
            Tracker.shared.autoStart(store.trips, me: store.me?.id)
            Notices.schedule()
            await follows.refreshAll()
            await flow.checkClipboard()
        }
        .onChange(of: phase) { _, now in
            if now == .background {
                wasAway = true
                flow.leftApp()
            }
            // Back in the app: tracking picks up (or stops after the trip's last day), the notifications look again.
            guard now == .active else { return }
            if store.live { Tracker.shared.autoStart(store.trips, me: store.me?.id) }
            Task {
                await Notices.check(foreground: true)
                await follows.refreshAll()
            }
            // Only after really being away: a question from iOS over the app makes it active again too.
            if wasAway {
                wasAway = false
                Task { await flow.checkClipboard() }
            }
        }
        // A session the server no longer accepts goes back to signing in, never on to the demo's trips.
        .onChange(of: signedOut) { _, out in if out { session += 1 } }
        .onChange(of: store.sessionExpired) { _, expired in
            if expired { withAnimation(.smooth(duration: 0.45)) { signedOut = true } }
        }
        .task {
            #if DEBUG
            if let host = UserDefaults.standard.string(forKey: "nettest") { await Api.netTest(host) }
            if UserDefaults.standard.bool(forKey: "keychaintest") { Keychain.selfTest() }
            #endif
            // Test mode proves itself at launch: one write that only ever reaches the log, never the server.
            if Api.dryRun { _ = try? await Api.shared.send("POST", "/api/dryrun-probe", body: ["probe": true]) }
        }
    }
}

extension RootView {
    /// markmysteps://follow?link=... or a Universal Link https://host/s/slug: the same flow as pasting it.
    fileprivate func handle(_ url: URL) {
        if url.scheme?.lowercased() == "markmysteps", url.host?.lowercased() != "follow" { return }
        flow.handleIncoming(url)
    }
}

struct MainTabs: View {
    let onSignIn: () -> Void
    var onRegister: () -> Void = {}
    @State private var tab: AppTab = MainTabs.startTab
    @State private var homeReset = 0
    @State private var travellersReset = 0
    @State private var settingsReset = 0
    /// A settings page to open from elsewhere: your account from the face on the homepage, Accounts from a request.
    @State private var settingsRequest: SettingsRequest?
    @Environment(FollowStore.self) private var follows

    private static var startTab: AppTab {
        switch Launch.page {
        case "travellers", "notices": .travellers
        case "settings": .settings
        default: .trips
        }
    }

    var body: some View {
        TabView(selection: $tab) {
            Tab("Reizen", systemImage: "safari", value: AppTab.trips) {
                HomeView(onAvatar: { open(.account) }, onRegister: onRegister, resetToken: homeReset)
            }
            // Reizigers is about your own account's people: not for a guest.
            Tab("Reizigers", systemImage: "person.2", value: AppTab.travellers) {
                TravellersView(resetToken: travellersReset, onOpenRequests: { open(.accounts) })
            }
            .hidden(Guest.on)
            Tab("Instellingen", systemImage: "gearshape", value: AppTab.settings) {
                SettingsView(onSignIn: onSignIn, resetToken: settingsReset, request: settingsRequest, onRequestDone: { settingsRequest = nil })
            }
        }
        // The bar always stays whole, also while scrolling: never shrunk into a circle.
        .tabBarMinimizeBehavior(.never)
        .sensoryFeedback(.selection, trigger: tab)
        // A followed trip to open: the homepage opens it.
        .onChange(of: follows.openRequest) { _, id in if id != nil { tab = .trips } }
        .onChange(of: tab) { old, new in
            // Back on Reizen from another tab: the home page starts at the top again.
            if new == .trips && old != .trips { homeReset += 1 }
            // A tab left behind opens at its top next time: Reizigers with the bell in view, Instellingen on its
            // main list instead of the sub page of before.
            if old == .travellers && new != .travellers { travellersReset += 1 }
            if old == .settings && new != .settings { settingsReset += 1 }
        }
    }

    private func open(_ section: SettingsSection) {
        tab = .settings
        // After the tab has changed, so the reset of a tab left behind never undoes it.
        DispatchQueue.main.async { settingsRequest = SettingsRequest(section: section, token: (settingsRequest?.token ?? 0) + 1) }
    }
}
