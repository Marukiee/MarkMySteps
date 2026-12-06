import SwiftUI

/// The invitations found at one launch, as one value for `.sheet(item:)`.
struct InviteBatch: Identifiable {
    let id = UUID()
    let invites: [Remote.Invite]
}

/// The trips you were invited to, each with Nee and Meedoen, as Android and the web. Being put on somebody's trip is
/// an invitation: until you join, the trip is not yours and nothing of yours (photos, route) goes into it. An answered
/// row folds away and the rest close up; joining the one trip you were asked to opens it. Later keeps them for the next
/// launch. `preview` (launch argument -invitePreview) shows it with your own trips and never sends anything.
struct InviteSheet: View {
    @Environment(Store.self) private var store
    @Environment(\.dismiss) private var dismiss
    @State var invites: [Remote.Invite]
    var preview = false
    let onOpen: (String) -> Void
    /// How many there were when it opened: the title keeps saying that while rows fold away.
    @State private var asked = 0
    @State private var busy: String?
    @State private var failed: String?
    @State private var joined: [String] = []
    /// The sheet is as tall as what is on it, and shrinks with it as rows fold away.
    @State private var height: CGFloat = 460

    var body: some View {
        VStack(spacing: 0) {
            CompassLogo(size: 44)
                .padding(.top, 26)
            Text(asked == 1 ? "Je bent uitgenodigd voor 1 reis" : "Je bent uitgenodigd voor \(asked) reizen")
                .font(.outfit(22, 650))
                .foregroundStyle(Brand.ink)
                .multilineTextAlignment(.center)
                .padding(.top, 14)
            Text("Pas als je meedoet zie je de reis en komen je foto's erbij.")
                .font(.inter(14, 500))
                .foregroundStyle(Brand.inkSoft)
                .multilineTextAlignment(.center)
                .frame(maxWidth: 290)
                .padding(.top, 8)
            VStack(spacing: 3) {
                ForEach(Array(invites.enumerated()), id: \.element.id) { i, invite in
                    row(invite, first: i == 0, last: i == invites.count - 1)
                        .transition(.asymmetric(insertion: .identity, removal: .opacity.combined(with: .scale(scale: 0.97, anchor: .top))))
                }
            }
            .padding(.top, 18)
            Button { dismiss() } label: {
                Text("Later")
                    .font(.outfit(15, 600))
                    .foregroundStyle(ButtonPair.app.ink)
                    .frame(maxWidth: .infinity, minHeight: 50)
                    .background(ButtonPair.app.tint, in: .capsule)
            }
            .buttonStyle(PressStyle(scale: 0.97))
            .padding(.top, 20)
        }
        .padding(.horizontal, 22)
        .padding(.bottom, 16)
        .fixedSize(horizontal: false, vertical: true)
        .onGeometryChange(for: CGFloat.self) { $0.size.height } action: { new in
            withAnimation(.calm) { height = new }
        }
        .presentationDetents([.height(height)])
        .presentationBackground(Brand.paper)
        .onAppear { if asked == 0 { asked = invites.count } }
        .frame(maxHeight: .infinity, alignment: .top)
    }

    private func row(_ invite: Remote.Invite, first: Bool, last: Bool) -> some View {
        VStack(alignment: .leading, spacing: 10) {
            HStack(spacing: 12) {
                // A photo when the trip has one; a pin when it does not, never an empty frame.
                Group {
                    if let cover = invite.coverId {
                        RemotePhoto(id: cover)
                    } else {
                        Image(systemName: "mappin").font(.system(size: 17, weight: .semibold)).foregroundStyle(ButtonPair.app.ink)
                            .frame(maxWidth: .infinity, maxHeight: .infinity).background(ButtonPair.app.tint)
                    }
                }
                .frame(width: 44, height: 44)
                .clipShape(.rect(cornerRadius: 12))
                VStack(alignment: .leading, spacing: 2) {
                    Text(invite.title).font(.outfit(16, 600)).foregroundStyle(Brand.ink).lineLimit(2)
                    Text(failed == invite.id ? "Dat lukte niet, probeer het opnieuw" : "door \(invite.owner)")
                        .font(.inter(13, 500))
                        .foregroundStyle(failed == invite.id ? Color.red : Brand.inkSoft)
                        .lineLimit(1)
                }
                Spacer(minLength: 0)
            }
            HStack(spacing: 6) {
                Button { answer(invite, join: false) } label: {
                    Text("Nee").font(.outfit(15, 600)).foregroundStyle(ButtonPair.app.ink)
                        .frame(maxWidth: .infinity, minHeight: 42).background(ButtonPair.app.tint, in: .capsule)
                }
                .buttonStyle(PressStyle(scale: 0.96))
                Button { answer(invite, join: true) } label: {
                    Text("Meedoen").font(.outfit(15, 600)).foregroundStyle(.white)
                        .frame(maxWidth: .infinity, minHeight: 42).background(Brand.accent, in: .capsule)
                }
                .buttonStyle(PressStyle(scale: 0.96))
            }
            .disabled(busy == invite.id)
            .opacity(busy == invite.id ? 0.6 : 1)
        }
        .padding(10)
        .background(Brand.raised)
        .clipShape(UnevenRoundedRectangle(
            topLeadingRadius: first ? 20 : 6, bottomLeadingRadius: last ? 20 : 6,
            bottomTrailingRadius: last ? 20 : 6, topTrailingRadius: first ? 20 : 6
        ))
    }

    private func answer(_ invite: Remote.Invite, join: Bool) {
        guard busy == nil else { return }
        busy = invite.id
        failed = nil
        Task {
            defer { busy = nil }
            if !preview {
                do { try await Remote.answerInvite(invite.id, join: join) } catch { failed = invite.id; return }
            }
            Haptic.tap()
            if join {
                joined.append(invite.id)
                // The trip belongs on the list, and on the page it opens on.
                if !preview { await store.load() }
            }
            withAnimation(.calm) { invites.removeAll { $0.id == invite.id } }
            guard invites.isEmpty else { return }
            try? await Task.sleep(for: .milliseconds(380))
            dismiss()
            if !preview, asked == 1, joined.count == 1 { onOpen(joined[0]) }
        }
    }
}
