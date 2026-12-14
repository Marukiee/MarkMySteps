import SwiftUI

/// "Reis volgen": a field for the link (the clipboard's link already in it), then the password when the link has
/// one. A link that comes in from outside runs the same steps, with the field filled in for you.
struct FollowSheet: View {
    @Bindable var flow: FollowFlow
    @Environment(\.dismiss) private var dismiss
    @FocusState private var focused: Bool

    var body: some View {
        NavigationStack {
            VStack(alignment: .leading, spacing: 10) {
                switch flow.step {
                case .link:
                    TextField("Link van de reis", text: $flow.field)
                        .font(.inter(17, 500))
                        .focused($focused)
                        .textInputAutocapitalization(.never)
                        .autocorrectionDisabled()
                        .keyboardType(.URL)
                        .submitLabel(.go)
                        .onSubmit { flow.submitLink() }
                        .padding(.horizontal, 16)
                        .frame(height: 54)
                        .background(Brand.raised, in: .rect(cornerRadius: 18))
                    // The system's paste button, as in Link gekopieerd: it always pastes, also when the clipboard
                    // was not recognised as a link, and asks nothing (Link plakken opened an empty field).
                    PasteButton(supportedContentTypes: [.url, .plainText]) { flow.pastedHere($0) }
                        .buttonBorderShape(.capsule)
                        .controlSize(.large)
                        .labelStyle(.titleAndIcon)
                        .tint(Brand.accent)
                        .padding(.top, 2)
                case .working:
                    HStack(spacing: 12) {
                        ProgressView()
                        Text(flow.field).font(.inter(15, 500)).foregroundStyle(Brand.inkSoft).lineLimit(1).truncationMode(.middle)
                    }
                    .frame(maxWidth: .infinity, minHeight: 54, alignment: .leading)
                    .padding(.horizontal, 16)
                    .background(Brand.raised, in: .rect(cornerRadius: 18))
                case let .password(title):
                    Text("Deze reis heeft een wachtwoord").font(.outfit(19, 620)).foregroundStyle(Brand.ink)
                    if !title.isEmpty { Text(title).font(.inter(15, 500)).foregroundStyle(Brand.inkSoft) }
                    SecureField("Wachtwoord", text: $flow.password)
                        .font(.inter(17, 500))
                        .focused($focused)
                        .textContentType(.password)
                        .submitLabel(.go)
                        .onSubmit { flow.submitPassword() }
                        .padding(.horizontal, 16)
                        .frame(height: 54)
                        .background(Brand.raised, in: .rect(cornerRadius: 18))
                        .padding(.top, 4)
                }
                if let error = flow.error {
                    Text(error).font(.inter(14, 500)).foregroundStyle(.red).padding(.leading, 4)
                        .transition(.opacity)
                }
                Spacer(minLength: 0)
            }
            .padding(16)
            .background(Brand.paper)
            .animation(.calm, value: flow.step)
            .animation(.calm, value: flow.error)
            .navigationTitle("Reis volgen")
            .navigationBarTitleDisplayMode(.inline)
            .toolbar {
                ToolbarItem(placement: .cancellationAction) { Button(role: .cancel) { dismiss() }.tint(.primary) }
                ToolbarItem(placement: .confirmationAction) {
                    switch flow.step {
                    case .link: Button("Volgen", role: .confirm) { flow.submitLink() }.disabled(flow.field.trimmingCharacters(in: .whitespaces).isEmpty)
                    case .working: Button("Volgen", role: .confirm) {}.disabled(true)
                    case .password: Button("Openen", role: .confirm) { flow.submitPassword() }.disabled(flow.password.isEmpty)
                    }
                }
            }
            // An error belongs to what was typed when it appeared: typing again clears it, so it never stays on a new value.
            .onChange(of: flow.field) { flow.error = nil }
            .onAppear { focused = flow.step != .working }
            .onChange(of: flow.step) { _, step in focused = step != .working }
        }
        // Just tall enough for what it asks (Mark: with the keyboard up the sheet stood far too high, mostly empty).
        .presentationDetents([.height(sheetHeight)])
    }

    // Room for an error line only while there is one (Mark: still too much space under the field).
    private var sheetHeight: CGFloat {
        let base: CGFloat = switch flow.step {
        case .password: 196
        // The field and the paste button; while it works the same height, so the sheet does not jump.
        default: 188
        }
        return base + (flow.error == nil ? 0 : 30)
    }
}

/// "Link gekopieerd? Volg de reis": the system's paste button, so the clipboard is only read when it is tapped.
struct FollowClipboardSheet: View {
    let flow: FollowFlow

    var body: some View {
        VStack(spacing: 12) {
            Image(systemName: "link")
                .font(.system(size: 26, weight: .semibold))
                .foregroundStyle(Brand.accent)
                .frame(width: 64, height: 64)
                .background(Brand.accent.opacity(0.14), in: .circle)
            Text("Link gekopieerd? Volg de reis").font(.outfit(21, 650)).foregroundStyle(Brand.ink).multilineTextAlignment(.center)
            PasteButton(supportedContentTypes: [.url, .plainText]) { providers in flow.pasted(providers) }
                .buttonBorderShape(.capsule)
                .controlSize(.large)
                .labelStyle(.titleAndIcon)
                .tint(Brand.accent)
                .padding(.top, 4)
            Button { flow.dismissClipboard() } label: { Text("Niet nu").font(.outfit(16, 650)) }
                .buttonStyle(TonalButtonStyle())
        }
        .frame(maxWidth: .infinity)
        .padding(20)
        .background(Brand.paper)
        .presentationDetents([.height(290)])
    }
}

/// A followed trip whose link password no longer works: asked again when the trip opens.
struct FollowPasswordSheet: View {
    let key: String
    let title: String
    var onDone: () -> Void
    @Environment(\.dismiss) private var dismiss
    @State private var password = ""
    @State private var busy = false
    @State private var error: String?
    @FocusState private var focused: Bool

    var body: some View {
        NavigationStack {
            VStack(alignment: .leading, spacing: 10) {
                Text("Deze reis heeft een wachtwoord").font(.outfit(19, 620)).foregroundStyle(Brand.ink)
                Text(title).font(.inter(15, 500)).foregroundStyle(Brand.inkSoft)
                SecureField("Wachtwoord", text: $password)
                    .font(.inter(17, 500))
                    .focused($focused)
                    .textContentType(.password)
                    .submitLabel(.go)
                    .onSubmit(save)
                    .padding(.horizontal, 16)
                    .frame(height: 54)
                    .background(Brand.raised, in: .rect(cornerRadius: 18))
                    .padding(.top, 4)
                if let error {
                    Text(error).font(.inter(14, 500)).foregroundStyle(.red).padding(.leading, 4).transition(.opacity)
                }
                Spacer(minLength: 0)
            }
            .padding(16)
            .background(Brand.paper)
            .animation(.calm, value: error)
            .navigationTitle("Reis volgen")
            .navigationBarTitleDisplayMode(.inline)
            .toolbar {
                ToolbarItem(placement: .cancellationAction) { Button(role: .cancel) { dismiss() }.tint(.primary) }
                ToolbarItem(placement: .confirmationAction) {
                    Button("Openen", role: .confirm, action: save).disabled(password.isEmpty || busy)
                }
            }
            .onAppear { focused = true }
        }
        .presentationDetents([.height(280)])
    }

    private func save() {
        guard !password.isEmpty, !busy else { return }
        busy = true
        error = nil
        Task {
            if let message = await FollowStore.shared.unlock(key, password: password) {
                error = message
            } else {
                Haptic.tap()
                dismiss()
                onDone()
            }
            busy = false
        }
    }
}

/// An empty state in the app's way: an icon in a tonal circle, a bold title, a sentence and one main button.
struct EmptyPanel: View {
    var symbol: String?
    let title: String
    let text: String
    let button: String
    var buttonSymbol: String?
    let action: () -> Void

    var body: some View {
        VStack(spacing: 12) {
            if let symbol {
                Image(systemName: symbol)
                    .font(.system(size: 26, weight: .semibold))
                    .foregroundStyle(Brand.accent)
                    .frame(width: 64, height: 64)
                    .background(Brand.accent.opacity(0.14), in: .circle)
            }
            Text(title).font(.outfit(21, 650)).tracking(-0.2).foregroundStyle(Brand.ink)
            Text(text)
                .font(.inter(15, 450))
                .foregroundStyle(Brand.inkSoft)
                .multilineTextAlignment(.center)
            Button(action: action) {
                Group {
                    if let buttonSymbol { Label(button, systemImage: buttonSymbol) } else { Text(button) }
                }
                .font(.outfit(16, 650))
                .frame(maxWidth: .infinity)
                .frame(height: 22)
            }
            .buttonStyle(.borderedProminent)
            .buttonBorderShape(.capsule)
            .controlSize(.large)
            .padding(.top, 6)
        }
        .frame(maxWidth: .infinity)
        .padding(22)
        .background(Brand.raised, in: .rect(cornerRadius: 26))
    }
}

/// The empty "Gevolgd" row of a guest: what following is, and how to start.
struct FollowEmpty: View {
    var body: some View {
        EmptyPanel(title: "Volg een reis",
                   text: "Kreeg je een link van een reis? Plak hem hier en volg de reis, zonder account.",
                   button: "Link plakken", buttonSymbol: "link") { FollowFlow.shared.present() }
    }
}
