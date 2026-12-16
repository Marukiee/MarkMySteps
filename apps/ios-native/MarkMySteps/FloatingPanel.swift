import SwiftUI

/*
 * Short questions with one field (rename a trip, follow a trip, the password of a followed trip) open as a small
 * panel floating just above the keyboard, the page dimmed behind it (Mark: a sheet running on under the keyboard
 * was not needed, and came up behind it). One layer over the whole app shows them, above the tab bar.
 */
@Observable final class Panels {
    static let shared = Panels()
    /// The trip being renamed.
    var renaming: Trip?
    /// A followed trip whose link asks its password again.
    var followPassword: FollowPasswordAsk?
    /// A photo being cut to your profile photo.
    var crop: CropAsk?
    /// Your profile photo, looked at large.
    var peek: PeekPhoto?

    private init() {}
}

struct FollowPasswordAsk: Identifiable {
    let id = UUID()
    let key: String
    let title: String
    let onDone: () -> Void
}

/// The layer over the app with its panels.
struct PanelLayer: View {
    @Bindable var flow: FollowFlow
    private let panels = Panels.shared

    private enum Shown: Identifiable {
        case follow, rename(Trip), password(FollowPasswordAsk), crop(CropAsk)

        var id: String {
            switch self {
            case .follow: "follow"
            case .rename(let trip): "rename/\(trip.id)"
            case .password(let ask): "password/\(ask.id)"
            case .crop(let ask): "crop/\(ask.id)"
            }
        }

        var holdsPhoto: Bool { if case .crop = self { true } else { false } }
    }

    private var wanted: Shown? {
        if flow.presented { return .follow }
        if let trip = panels.renaming { return .rename(trip) }
        if let ask = panels.followPassword { return .password(ask) }
        if let ask = panels.crop { return .crop(ask) }
        return nil
    }

    var body: some View {
        ZStack {
            PanelHost(wanted: wanted, close: close, holdsPhoto: \.holdsPhoto) { shown in
                switch shown {
                case .follow: FollowPanel(flow: flow)
                case .rename(let trip): RenamePanel(trip: trip) { panels.renaming = nil }
                case .password(let ask): FollowPasswordPanel(ask: ask) { panels.followPassword = nil }
                case .crop(let ask): CropPanel(ask: ask) { panels.crop = nil }
                }
            }
            PeekLayer()
        }
    }

    private func close() {
        flow.presented = false
        panels.renaming = nil
        panels.followPassword = nil
        panels.crop = nil
    }
}

/// Shows the panel that is wanted: the dim, and the panel on top of the keyboard.
struct PanelHost<Shown: Identifiable, Panel: View>: View {
    let wanted: Shown?
    let close: () -> Void
    /// A panel with a photo to move: a drag in it is for the photo, not for closing. It has no keyboard to stand on, so
    /// it comes up to the middle of the screen, as on Android; lower down it covered half of the tab bar.
    var holdsPhoto: (Shown) -> Bool = { _ in false }
    @ViewBuilder let panel: (Shown) -> Panel
    /// The panel on screen. It outlives the question it was opened for until it has slid away: SwiftUI's own transition
    /// left it standing at the bottom once the keyboard went down with it.
    @State private var shown: Shown?
    /// Below the screen: where it comes from and goes to.
    @State private var away = true
    /// How far the panel is pulled down: it follows the thumb and closes when let go far enough, as a sheet does.
    @State private var drag: CGFloat = 0
    @Environment(\.accessibilityReduceMotion) private var reduceMotion

    var body: some View {
        ZStack(alignment: shown.map(holdsPhoto) == true ? .center : .bottom) {
            if let shown {
                Color.black.opacity(away ? 0 : 0.22 * max(0, 1 - drag / 300))
                    .ignoresSafeArea()
                    .onTapGesture(perform: close)
                    .allowsHitTesting(!away)
                panel(shown)
                .id(shown.id)
                // One piece: a button just pressed moved on its own clock and came loose from the panel.
                .geometryGroup()
                // The same room on both sides and above the keyboard, as on Android.
                .padding(.horizontal, 12)
                .padding(.bottom, 12)
                // Up from below with the keyboard and down with it again, solid all the way: while it faded, the words of
                // the card behind it showed through its own.
                .offset(y: away && !reduceMotion ? (holdsPhoto(shown) ? 900 : 360) : drag)
                .opacity(away && reduceMotion ? 0 : 1)
                .simultaneousGesture(pull, isEnabled: !holdsPhoto(shown))
                .allowsHitTesting(!away)
            }
        }
        // Also at the start: the app may have been opened by a link.
        .onChange(of: wanted?.id, initial: true) { _, id in
            if id != nil {
                shown = wanted
                drag = 0
                // A moment later, so it starts below the screen.
                Task { withAnimation(.smooth(duration: 0.32)) { away = false } }
            } else if shown != nil {
                // The keyboard goes down with the panel, not after it.
                UIApplication.shared.sendAction(#selector(UIResponder.resignFirstResponder), to: nil, from: nil, for: nil)
                withAnimation(.smooth(duration: 0.32)) { away = true } completion: {
                    if wanted == nil { shown = nil; drag = 0 }
                }
            }
        }
    }

    private var pull: some Gesture {
        DragGesture(minimumDistance: 8)
            .onChanged { value in
                let pull = value.translation.height
                // Upwards it gives only a little.
                drag = pull > 0 ? pull : pull / 8
            }
            .onEnded { value in
                if value.translation.height > 70 || value.predictedEndTranslation.height > 180 {
                    close()
                } else {
                    withAnimation(.smooth(duration: 0.3)) { drag = 0 }
                }
            }
    }
}

/// The panel itself, in the sizes of the Android one: the title large on the left, the field, and the buttons under
/// it. It closes with a pull down or a tap beside it, and where there is something to cancel with Annuleren.
struct FloatingPanel<Content: View, Buttons: View>: View {
    let title: String
    /// With a name, a round cross in the corner closes the panel (what it says for VoiceOver); without, there is none.
    var closeLabel: String?
    let onClose: () -> Void
    @ViewBuilder var content: Content
    @ViewBuilder var buttons: Buttons

    var body: some View {
        VStack(alignment: .leading, spacing: 0) {
            HStack(spacing: 12) {
                Text(title).font(.outfit(26, 650)).foregroundStyle(Brand.ink).lineLimit(1).minimumScaleFactor(0.8)
                    .accessibilityAddTraits(.isHeader)
                if let closeLabel {
                    Spacer(minLength: 0)
                    Button(action: onClose) {
                        Image(systemName: "xmark").font(.system(size: 14, weight: .semibold)).foregroundStyle(Brand.ink).frame(width: 30, height: 30)
                    }
                    .buttonStyle(.glass)
                    .buttonBorderShape(.circle)
                    .accessibilityLabel(closeLabel)
                }
            }
            content.padding(.top, 16)
            HStack(spacing: 8) { buttons }.padding(.top, 18)
        }
        .padding(.horizontal, 20)
        .padding(.top, 22)
        .padding(.bottom, 20)
        .frame(maxWidth: .infinity, alignment: .leading)
        .background(Brand.raised, in: .rect(cornerRadius: 28))
        .accessibilityElement(children: .contain)
        .accessibilityAddTraits(.isModal)
        .accessibilityAction(.escape, onClose)
    }
}

/// A field in a panel: a sunken box as on the sign-in page, with room for something at its end, its name above it
/// where the title does not already say what goes in.
struct PanelField<Content: View>: View {
    var label: String?
    @ViewBuilder var content: Content

    var body: some View {
        VStack(alignment: .leading, spacing: 6) {
            if let label { Text(label).font(.outfit(14, 600)).foregroundStyle(Brand.inkSoft).padding(.leading, 6) }
            HStack(spacing: 8) { content }
                .font(.inter(17))
                .padding(.leading, 16)
                .padding(.trailing, 8)
                .frame(height: 50)
                .background(Brand.sunken, in: .rect(cornerRadius: 16))
                .nameLimitNote()
        }
    }
}

/// The story under one photo or film being written (an empty one removes it).
struct CaptionAsk: Identifiable {
    let trip: Trip
    let mediaId: String
    let video: Bool
    /// What is there now; nil for none yet.
    let current: String?
    let onSaved: (String?) -> Void
    var id: String { mediaId }
}

/// The story under a photo: a few lines that grow, and one wide button. Emptied again, the button takes the story away
/// and turns red; unchanged, it is off.
struct CaptionPanel: View {
    let ask: CaptionAsk
    let onClose: () -> Void
    @State private var text: String
    @State private var busy = false
    @State private var error: String?
    @FocusState private var focused: Bool

    init(ask: CaptionAsk, onClose: @escaping () -> Void) {
        self.ask = ask
        self.onClose = onClose
        _text = State(initialValue: ask.current ?? "")
    }

    private var trimmed: String { text.trimmingCharacters(in: .whitespacesAndNewlines) }
    private var before: String { (ask.current ?? "").trimmingCharacters(in: .whitespacesAndNewlines) }
    private var removing: Bool { trimmed.isEmpty && !before.isEmpty }
    private var canSave: Bool { trimmed != before }

    var body: some View {
        FloatingPanel(title: ask.video ? "Verhaaltje bij deze video" : "Verhaaltje bij deze foto", closeLabel: "Sluiten", onClose: onClose) {
            VStack(alignment: .leading, spacing: 8) {
                TextField("Wat gebeurde hier?", text: $text, axis: .vertical)
                    .font(.inter(17))
                    .lineLimit(3...7)
                    .focused($focused)
                    .padding(.horizontal, 16)
                    .padding(.vertical, 13)
                    .frame(maxWidth: .infinity, alignment: .leading)
                    .background(Brand.sunken, in: .rect(cornerRadius: 16))
                    .nameLimit($text, CaptionAsk.limit)
                    .nameLimitNote()
                    .onChange(of: text) { error = nil }
                if let error {
                    Text(error).font(.inter(14, 500)).foregroundStyle(Brand.danger).padding(.leading, 6).transition(.opacity)
                }
            }
            .animation(.calm, value: error)
        } buttons: {
            ActionButton(title: removing ? "Verhaaltje weghalen" : "Opslaan", kind: removing ? .dangerMain : .main, busy: busy, enabled: canSave, action: save)
        }
        .onAppear { focused = true }
    }

    private func save() {
        guard canSave, !busy else { return }
        busy = true
        Task {
            do {
                let kept = try await Remote.setCaption(ask.trip, mediaId: ask.mediaId, text: trimmed)
                Haptic.tap()
                ask.onSaved(kept)
                onClose()
            } catch {
                self.error = (error as? Api.Failure)?.message ?? "Opslaan lukte niet"
            }
            busy = false
        }
    }
}

extension CaptionAsk {
    /// As many characters as the server takes.
    static let limit = 1000
}

/// A new name for a trip: the field already filled in, Opslaan once it is different.
struct RenamePanel: View {
    let trip: Trip
    let onClose: () -> Void
    @Environment(Store.self) private var store
    @State private var title: String
    @State private var busy = false
    @State private var error: String?
    @FocusState private var focused: Bool

    init(trip: Trip, onClose: @escaping () -> Void) {
        self.trip = trip
        self.onClose = onClose
        _title = State(initialValue: trip.title)
    }

    private var trimmed: String { title.trimmingCharacters(in: .whitespacesAndNewlines) }
    private var canSave: Bool { !trimmed.isEmpty && trimmed != trip.title }

    var body: some View {
        FloatingPanel(title: "Hernoemen", onClose: onClose) {
            VStack(alignment: .leading, spacing: 8) {
                PanelField {
                    TextField("Naam van de reis", text: $title)
                        // A trip's name is mostly places: no correction of Wenen into Weber, as in Nieuwe reis.
                        .autocorrectionDisabled()
                        .focused($focused)
                        .submitLabel(.done)
                        .onSubmit(save)
                        .onChange(of: title) { error = nil }
                        .nameLimit($title, NameLimit.trip)
                }
                if let error {
                    Text(error).font(.inter(14, 500)).foregroundStyle(Brand.danger).padding(.leading, 6).transition(.opacity)
                }
            }
            .animation(.calm, value: error)
        } buttons: {
            ActionButton(title: "Annuleren", kind: .second, action: onClose)
            // Stays in its own colour while busy; a second tap is ignored in save().
            ActionButton(title: "Opslaan", busy: busy, enabled: canSave, action: save)
        }
        .onAppear { focused = true }
    }

    private func save() {
        guard canSave, !busy else { return }
        busy = true
        Task {
            do {
                try await Remote.renameTrip(trip, trimmed)
                Haptic.tap()
                await store.load()
                onClose()
            } catch {
                self.error = (error as? Api.Failure)?.message ?? "Hernoemen lukte niet"
            }
            busy = false
        }
    }
}

/// What a visitor is called under a comment, asked once on a followed trip.
struct GuestNamePanel: View {
    let onClose: () -> Void
    let onName: (String) -> Void
    @State private var name: String
    @FocusState private var focused: Bool

    init(name: String, onClose: @escaping () -> Void, onName: @escaping (String) -> Void) {
        self.onClose = onClose
        self.onName = onName
        _name = State(initialValue: name)
    }

    private var trimmed: String { name.trimmingCharacters(in: .whitespacesAndNewlines) }

    var body: some View {
        FloatingPanel(title: "Hoe heet je?", onClose: onClose) {
            PanelField(label: "Zo staat je naam bij je reactie") {
                TextField("Je naam", text: $name)
                    .textContentType(.name)
                    .textInputAutocapitalization(.words)
                    .autocorrectionDisabled()
                    .focused($focused)
                    .submitLabel(.done)
                    .onSubmit(done)
                    .nameLimit($name, NameLimit.guest)
            }
        } buttons: {
            ActionButton(title: "Annuleren", kind: .second, action: onClose)
            ActionButton(title: "Versturen", enabled: !trimmed.isEmpty, action: done)
        }
        .onAppear { focused = true }
    }

    private func done() {
        guard !trimmed.isEmpty else { return }
        onName(trimmed)
    }
}

/// "Reis volgen": the link (the clipboard's link already in when it holds one), then the password when the link
/// has one. A link that comes in from outside runs the same steps, with the field filled in for you.
struct FollowPanel: View {
    @Bindable var flow: FollowFlow
    @FocusState private var focused: Field?
    /// The field on show. While the link or the password is checked it stays what it was.
    @State private var shown: Field = .link
    /// The trip that asks a password, kept while the password is checked.
    @State private var title = ""

    enum Field { case link, password }

    private var working: Bool { flow.step == .working }

    /// While the link is checked what is typed is ignored, so the keyboard can stay and the panel stays put.
    private var link: Binding<String> {
        Binding(get: { flow.field }, set: { if flow.step == .link { flow.field = $0 } })
    }

    var body: some View {
        FloatingPanel(title: "Reis volgen", onClose: { flow.presented = false }) {
            VStack(alignment: .leading, spacing: 8) {
                if shown == .password {
                    PasswordLine(title: title).transition(.opacity)
                }
                // Both fields stay in place, one over the other, so the keyboard goes from the one to the other
                // without dropping away in between; the panel only grows for the line above.
                ZStack {
                    PanelField(label: "Link van de reis") {
                        TextField("https://", text: link)
                            .focused($focused, equals: .link)
                            .textInputAutocapitalization(.never)
                            .autocorrectionDisabled()
                            .keyboardType(.URL)
                            .submitLabel(.go)
                            .onSubmit { if flow.step == .link { flow.submitLink() } }
                        // The system's paste button: it always pastes, also when the clipboard was not recognised
                        // as a link, and asks nothing.
                        if flow.field.isEmpty && flow.step == .link {
                            PasteButton(supportedContentTypes: [.url, .plainText]) { flow.pastedHere($0) }
                                .labelStyle(.iconOnly)
                                .buttonBorderShape(.circle)
                                .tint(Brand.accent)
                        }
                    }
                    .opacity(shown == .link ? 1 : 0)
                    .allowsHitTesting(shown == .link)
                    .accessibilityHidden(shown != .link)
                    if shown == .password {
                        PanelField(label: "Wachtwoord") {
                            SecureField("", text: $flow.password)
                                .focused($focused, equals: .password)
                                .textContentType(.password)
                                .submitLabel(.go)
                                .onSubmit { if flow.step != .working { flow.submitPassword() } }
                        }
                    }
                }
                // The fields change in place, without a fade.
                .transaction(value: shown) { $0.animation = nil }
                if let error = flow.error {
                    Text(error).font(.inter(14, 500)).foregroundStyle(Brand.danger).padding(.leading, 6).transition(.opacity)
                }
            }
            .animation(.calm, value: shown)
            .animation(.calm, value: flow.error)
        } buttons: {
            // One button whose words change in place with the field.
            ActionButton(title: shown == .link ? "Volgen" : "Openen", busy: working,
                         enabled: shown == .link ? !flow.field.trimmingCharacters(in: .whitespaces).isEmpty : !flow.password.isEmpty) {
                guard !working else { return }
                if shown == .link { flow.submitLink() } else { flow.submitPassword() }
            }
            .transaction(value: shown) { $0.animation = nil }
        }
        // An error belongs to what was typed when it appeared: typing again clears it.
        .onChange(of: flow.field) { flow.error = nil }
        .onChange(of: flow.password) { flow.error = nil }
        .onAppear { follow(flow.step); focused = shown }
        .onChange(of: flow.step) { _, step in follow(step) }
        .onChange(of: shown) { _, now in focused = now }
    }

    private func follow(_ step: FollowFlow.Step) {
        switch step {
        case .link: shown = .link
        case let .password(name):
            if !name.isEmpty || title.isEmpty { title = name }
            shown = .password
        case .working: break
        }
    }
}

/// A followed trip whose link password no longer works: asked again when the trip opens.
struct FollowPasswordPanel: View {
    let ask: FollowPasswordAsk
    let onClose: () -> Void
    @State private var password = ""
    @State private var busy = false
    @State private var error: String?
    @FocusState private var focused: Bool

    var body: some View {
        FloatingPanel(title: "Reis volgen", onClose: onClose) {
            VStack(alignment: .leading, spacing: 8) {
                PasswordLine(title: ask.title)
                PanelField(label: "Wachtwoord") {
                    SecureField("", text: $password)
                        .focused($focused)
                        .textContentType(.password)
                        .submitLabel(.go)
                        .onSubmit(save)
                        .onChange(of: password) { error = nil }
                }
                if let error {
                    Text(error).font(.inter(14, 500)).foregroundStyle(Brand.danger).padding(.leading, 6).transition(.opacity)
                }
            }
            .animation(.calm, value: error)
        } buttons: {
            ActionButton(title: "Openen", busy: busy, enabled: !password.isEmpty, action: save)
        }
        .onAppear { focused = true }
    }

    private func save() {
        guard !password.isEmpty, !busy else { return }
        busy = true
        error = nil
        Task {
            if let message = await FollowStore.shared.unlock(ask.key, password: password) {
                error = message
            } else {
                Haptic.tap()
                onClose()
                ask.onDone()
            }
            busy = false
        }
    }
}

/// Why a password is asked: the trip has one.
private struct PasswordLine: View {
    let title: String

    var body: some View {
        Text(title.isEmpty ? "Deze reis heeft een wachtwoord." : "\(title) heeft een wachtwoord.")
            .font(.inter(15, 500)).foregroundStyle(Brand.inkSoft).lineLimit(2)
            // Belongs to the title above it: starts where that starts, with room before the field's own name.
            .padding(.bottom, 6)
    }
}
