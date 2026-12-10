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
            .onAppear { focused = flow.step != .working }
            .onChange(of: flow.step) { _, step in focused = step != .working }
        }
        .presentationDetents([.height(300)])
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

/// The empty homepage of a guest, and of the "Gevolgd" row without trips: what this is for, and how to start.
struct FollowEmpty: View {
    var body: some View {
        VStack(alignment: .leading, spacing: 14) {
            Text("Volg reizen die met je gedeeld zijn, zonder account.")
                .font(.inter(15, 500))
                .foregroundStyle(Brand.inkSoft)
            Button { FollowFlow.shared.present() } label: {
                Label("Link plakken", systemImage: "link").font(.outfit(15, 600))
            }
            .buttonStyle(.borderedProminent)
            .controlSize(.large)
        }
        .frame(maxWidth: .infinity, alignment: .leading)
        .padding(18)
        .background(Brand.raised, in: .rect(cornerRadius: 22))
    }
}
