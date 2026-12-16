import SwiftUI

/// The invitations found at one launch, as one value for `.sheet(item:)`.
struct InviteBatch: Identifiable {
    let id = UUID()
    let invites: [Remote.Invite]
}

/// The trips you were invited to, each with Afwijzen and Meedoen, as Android and the web. Being put on somebody's trip is
/// an invitation: until you join, the trip is not yours and nothing of yours (photos, route) goes into it. An answered
/// row folds away and the rest close up; joining the one trip you were asked to opens it. The cross keeps them for the
/// next launch. `preview` (launch argument -invitePreview) shows it with your own trips and never sends anything.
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
    /// The sheet is as tall as what is on it, and shrinks with it as rows fold away. With more invitations than fit,
    /// the trips scroll under the title and the cross.
    @State private var top: CGFloat = 92
    @State private var trips: CGFloat?
    /// As far from the edge at the bottom as at the sides.
    private static let edge: CGFloat = 22

    /// Until the trips have been laid out: what they come to, so the sheet opens at its own height.
    private var tripsHeight: CGFloat {
        trips ?? (invites.count == 1 ? 272 : CGFloat(invites.count) * 234 - 22)
    }

    var body: some View {
        VStack(spacing: 0) {
            // Later was a third answer in words under the two others; a cross in the corner says it better (Mark).
            SheetHead(title: asked == 1 ? "Je bent uitgenodigd" : "Je bent uitgenodigd voor \(asked) reizen",
                      text: "Je foto's komen er pas bij als je meedoet.", close: "Later") { dismiss() }
            .padding(.top, Self.edge)
            .padding(.bottom, 18)
            .fixedSize(horizontal: false, vertical: true)
            .onGeometryChange(for: CGFloat.self) { $0.size.height } action: { top = $0 }
            ScrollView {
                VStack(spacing: 22) {
                    ForEach(invites) { invite in
                        row(invite)
                            .transition(.asymmetric(insertion: .identity, removal: .opacity.combined(with: .scale(scale: 0.97, anchor: .top))))
                    }
                }
                .onGeometryChange(for: CGFloat.self) { $0.size.height } action: { new in
                    if trips == nil { trips = new } else { withAnimation(.calm) { trips = new } }
                }
                .padding(.bottom, Self.edge)
            }
            .scrollBounceBehavior(.basedOnSize)
            .scrollIndicators(.hidden)
            // While an answered row folds away the rest stay standing on the sheet's bottom edge: hung from the top they
            // dipped under it and came back.
            .defaultScrollAnchor(.bottom, for: .alignment)
        }
        .padding(.horizontal, Self.edge)
        .ignoresSafeArea(.container, edges: .bottom)
        .modifier(SheetHeight(height: top + tripsHeight + Self.edge - SheetHeight.homeBar))
        .presentationBackground(Brand.paper)
        .onAppear { if asked == 0 { asked = invites.count } }
        .frame(maxHeight: .infinity, alignment: .top)
    }

    /// One trip: its cover with the name and who asks on it, as the trips on the home page, and the two answers under it
    /// on the sheet itself.
    private func row(_ invite: Remote.Invite) -> some View {
        VStack(alignment: .leading, spacing: 12) {
            Color.clear
                .frame(height: asked == 1 ? 210 : 150)
                .overlay {
                    let colour = invite.color ?? Self.colour(invite.id)
                    if let cover = invite.coverId { RemotePhoto(id: cover, size: "preview", missing: colour) } else { ColourCover(color: colour) }
                }
                .overlay {
                    LinearGradient(stops: [.init(color: .clear, location: 0.3), .init(color: Color(hex: 0x10151B, alpha: 0.75), location: 1)], startPoint: .top, endPoint: .bottom)
                }
                .overlay(alignment: .bottomLeading) {
                    VStack(alignment: .leading, spacing: 4) {
                        Text(invite.title).font(.outfit(asked == 1 ? 24 : 20, 600)).tracking(-0.3).foregroundStyle(.white).lineLimit(2).minimumScaleFactor(0.85)
                        Text("van \(invite.owner)").font(.inter(14, 500)).foregroundStyle(.white.opacity(0.85)).lineLimit(1)
                    }
                    .padding(18)
                }
                .clipShape(.rect(cornerRadius: 26))
                // A clipped photo still takes taps where it sticks out: the next trip's lay over the buttons of this one.
                .allowsHitTesting(false)
                .accessibilityElement(children: .combine)
            if failed == invite.id {
                Text("Dat lukte niet, probeer het opnieuw").font(.inter(14, 500)).foregroundStyle(Brand.danger).padding(.leading, 4)
                    .transition(.opacity)
            }
            HStack(spacing: 8) {
                // Words without a tint behind them, so Meedoen is the one button (Mark).
                Button { answer(invite, join: false) } label: {
                    Text("Afwijzen").font(.outfit(16, 600)).foregroundStyle(Brand.inkSoft)
                        .padding(.horizontal, 28).frame(minHeight: 50).contentShape(.rect)
                }
                .buttonStyle(PressStyle(scale: 0.96))
                Button { answer(invite, join: true) } label: {
                    Text("Meedoen").font(.outfit(16, 600)).foregroundStyle(.white)
                        .frame(maxWidth: .infinity, minHeight: 50).background(Brand.accent, in: .capsule)
                }
                .buttonStyle(PressStyle(scale: 0.96))
            }
            .disabled(busy == invite.id)
            .opacity(busy == invite.id ? 0.6 : 1)
        }
    }

    /// For a trip without a colour of its own, or a server that does not send it yet: one of the app's, always the same
    /// for one trip.
    private static func colour(_ id: String) -> Color {
        let choices: [UInt32] = [0x2BB6A8, 0xD08A2A, 0x7A5BD6, 0x5B8DEF, 0xC9772E]
        return Color(hex: choices[id.utf8.reduce(0) { ($0 &* 31 &+ Int($1)) & 0xFFFF } % choices.count])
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
            guard invites.count == 1 else {
                withAnimation(.calm) { invites.removeAll { $0.id == invite.id } }
                return
            }
            // The last one goes with the sheet: folding it away first left a title over nothing.
            dismiss()
            if !preview, asked == 1, joined.count == 1 { onOpen(joined[0]) }
        }
    }
}

/// The top of a small sheet that asks something: what it is about, a line under it and a cross in the corner, as the head
/// of the bell's panel.
struct SheetHead: View {
    let title: String
    let text: String
    /// What the cross means, for VoiceOver.
    let close: String
    let onClose: () -> Void

    var body: some View {
        HStack(alignment: .top, spacing: 12) {
            VStack(alignment: .leading, spacing: 4) {
                Text(title).font(.outfit(24, 650)).foregroundStyle(Brand.ink)
                Text(text).font(.inter(14, 500)).foregroundStyle(Brand.inkSoft)
            }
            .padding(.leading, 4)
            Spacer(minLength: 0)
            Button(action: onClose) {
                Image(systemName: "xmark").font(.system(size: 14, weight: .semibold)).foregroundStyle(Brand.ink).frame(width: 30, height: 30)
            }
            .buttonStyle(.glass)
            .buttonBorderShape(.circle)
            .accessibilityLabel(close)
        }
    }
}

/// A sheet's height, taken there step by step: given only the new height, the system jumped to it in one frame.
struct SheetHeight: ViewModifier, Animatable {
    /// The room the system keeps at the bottom of the screen: none on an iPhone with a home button.
    static var homeBar: CGFloat {
        UIApplication.shared.connectedScenes.lazy.compactMap { ($0 as? UIWindowScene)?.keyWindow?.safeAreaInsets.bottom }.first ?? 0
    }

    var height: CGFloat
    var animatableData: CGFloat {
        get { height }
        set { height = newValue }
    }

    func body(content: Content) -> some View { content.presentationDetents([.height(max(1, height))]) }
}
