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

    private init() {}
}

struct FollowPasswordAsk: Identifiable {
    let id = UUID()
    let key: String
    let title: String
    let onDone: () -> Void
}

/// The layer over the app that shows the open panel: the dim, and the panel on top of the keyboard.
struct PanelLayer: View {
    @Bindable var flow: FollowFlow
    private let panels = Panels.shared
    /// How far the panel is pulled down: it follows the thumb and closes when let go far enough, as a sheet does.
    @State private var drag: CGFloat = 0

    private var open: String? {
        if flow.presented { return "follow" }
        if let trip = panels.renaming { return "rename/\(trip.id)" }
        if let ask = panels.followPassword { return "password/\(ask.id)" }
        return nil
    }

    var body: some View {
        ZStack(alignment: .bottom) {
            if open != nil {
                Color.black.opacity(0.22 * max(0, 1 - drag / 300))
                    .ignoresSafeArea()
                    .onTapGesture(perform: close)
                    .transition(.opacity)
            }
            Group {
                if flow.presented {
                    FollowPanel(flow: flow)
                } else if let trip = panels.renaming {
                    RenamePanel(trip: trip) { panels.renaming = nil }
                } else if let ask = panels.followPassword {
                    FollowPasswordPanel(ask: ask) { panels.followPassword = nil }
                }
            }
            .padding(.horizontal, 10)
            .padding(.bottom, 8)
            // In as a sheet comes in: up 30 points while it appears; out the same way back.
            .transition(.offset(y: 30).combined(with: .opacity))
            .offset(y: drag)
            .simultaneousGesture(
                DragGesture(minimumDistance: 8)
                    .onChanged { value in
                        let pull = value.translation.height
                        // Upwards it gives only a little.
                        drag = pull > 0 ? pull : pull / 8
                    }
                    .onEnded { value in
                        if value.translation.height > 70 || value.predictedEndTranslation.height > 180 {
                            close()
                            // Back in place once it is gone, for the next panel.
                            Task { try? await Task.sleep(for: .seconds(0.3)); drag = 0 }
                        } else {
                            withAnimation(.smooth(duration: 0.3)) { drag = 0 }
                        }
                    }
            )
        }
        .animation(.smooth(duration: open == nil ? 0.24 : 0.28), value: open)
        // The keyboard goes down with the panel, not after it.
        .onChange(of: open == nil) { _, closed in
            if closed { UIApplication.shared.sendAction(#selector(UIResponder.resignFirstResponder), to: nil, from: nil, for: nil) }
        }
    }

    private func close() {
        flow.presented = false
        panels.renaming = nil
        panels.followPassword = nil
    }
}

/// The panel itself: a close button, the title in the middle, what confirms on the right, and the field below.
struct FloatingPanel<Confirm: View, Content: View>: View {
    let title: String
    let onClose: () -> Void
    @ViewBuilder var confirm: Confirm
    @ViewBuilder var content: Content

    var body: some View {
        VStack(alignment: .leading, spacing: 14) {
            ZStack {
                Text(title).font(.outfit(17, 650)).foregroundStyle(Brand.ink).lineLimit(1).padding(.horizontal, 110)
                HStack {
                    Button(action: onClose) {
                        Image(systemName: "xmark").font(.system(size: 17, weight: .semibold)).foregroundStyle(Brand.ink)
                    }
                    .buttonStyle(.glass)
                    .buttonBorderShape(.circle)
                    .controlSize(.large)
                    .accessibilityLabel("Sluiten")
                    Spacer(minLength: 0)
                    confirm
                }
            }
            content
        }
        .padding(14)
        .background(Brand.paper, in: .rect(cornerRadius: 34, style: .continuous))
    }
}

/// The confirming button of a panel: the accent, grey until it can be used.
struct PanelConfirm: View {
    var title: String?
    var busy = false
    let enabled: Bool
    let action: () -> Void

    var body: some View {
        Button(action: action) {
            ZStack {
                if let title { Text(title).font(.outfit(16, 650)).opacity(busy ? 0 : 1) }
                else { Image(systemName: "checkmark").font(.system(size: 17, weight: .bold)).opacity(busy ? 0 : 1) }
                if busy { ProgressView().controlSize(.small).tint(.white) }
            }
        }
        .buttonStyle(.glassProminent)
        .buttonBorderShape(title == nil ? .circle : .capsule)
        .controlSize(.large)
        .disabled(!enabled || busy)
    }
}

/// A field in a panel: a calm, sunken box with room for something at its end.
struct PanelField<Content: View>: View {
    @ViewBuilder var content: Content

    var body: some View {
        HStack(spacing: 8) { content }
            .font(.inter(17, 500))
            .padding(.leading, 16)
            .padding(.trailing, 8)
            .frame(height: 54)
            .background(Brand.raised, in: .rect(cornerRadius: 18))
    }
}

/// A new name for a trip: the field already filled in, the tick once it is different.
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
    private var canSave: Bool { !busy && !trimmed.isEmpty && trimmed != trip.title }

    var body: some View {
        FloatingPanel(title: "Hernoemen", onClose: onClose) {
            PanelConfirm(busy: busy, enabled: canSave, action: save)
        } content: {
            VStack(alignment: .leading, spacing: 8) {
                PanelField {
                    TextField("Naam van de reis", text: $title)
                        // A trip's name is mostly places: no correction of Wenen into Weber, as in Nieuwe reis.
                        .autocorrectionDisabled()
                        .focused($focused)
                        .submitLabel(.done)
                        .onSubmit(save)
                        .onChange(of: title) { _, t in
                            error = nil
                            if t.count > 120 { title = String(t.prefix(120)) }
                        }
                }
                if let error {
                    Text(error).font(.inter(14, 500)).foregroundStyle(.red).padding(.leading, 4).transition(.opacity)
                }
            }
            .animation(.calm, value: error)
        }
        .onAppear { focused = true }
    }

    private func save() {
        guard canSave else { return }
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
            if shown == .link {
                PanelConfirm(title: "Volgen", busy: working, enabled: !flow.field.trimmingCharacters(in: .whitespaces).isEmpty) { flow.submitLink() }
            } else {
                PanelConfirm(title: "Openen", busy: working, enabled: !flow.password.isEmpty) { flow.submitPassword() }
            }
        } content: {
            VStack(alignment: .leading, spacing: 8) {
                if shown == .password {
                    PasswordLine(title: title).transition(.opacity)
                }
                // Both fields stay in place, one over the other, so the keyboard goes from the one to the other
                // without dropping away in between; the panel only grows for the line above.
                ZStack {
                    PanelField {
                        TextField("Link van de reis", text: link)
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
                        PanelField {
                            SecureField("Wachtwoord van de link", text: $flow.password)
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
                    Text(error).font(.inter(14, 500)).foregroundStyle(.red).padding(.leading, 4).transition(.opacity)
                }
            }
            .animation(.calm, value: shown)
            .animation(.calm, value: flow.error)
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
            PanelConfirm(title: "Openen", busy: busy, enabled: !password.isEmpty, action: save)
        } content: {
            VStack(alignment: .leading, spacing: 8) {
                PasswordLine(title: ask.title)
                PanelField {
                    SecureField("Wachtwoord van de link", text: $password)
                        .focused($focused)
                        .textContentType(.password)
                        .submitLabel(.go)
                        .onSubmit(save)
                        .onChange(of: password) { error = nil }
                }
                if let error {
                    Text(error).font(.inter(14, 500)).foregroundStyle(.red).padding(.leading, 4).transition(.opacity)
                }
            }
            .animation(.calm, value: error)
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
            .font(.inter(15, 500)).foregroundStyle(Brand.inkSoft).lineLimit(2).padding(.leading, 4)
    }
}
