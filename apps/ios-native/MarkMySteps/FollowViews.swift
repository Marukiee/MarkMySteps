import SwiftUI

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

/// An empty state in the app's way: an icon in a tonal circle, a bold title, a sentence and one main button.
struct EmptyPanel: View {
    var symbol: String?
    let title: String
    let text: String
    var button: String?
    var buttonSymbol: String?
    var action: () -> Void = {}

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
            if let button {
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
        }
        .frame(maxWidth: .infinity)
        .padding(22)
        .background(Brand.raised, in: .rect(cornerRadius: 26))
    }
}

/// The empty "Gevolgd" row of a guest: what following is, and how to start.
struct FollowEmpty: View {
    var body: some View {
        // Only explains: Reis volgen beside the title is the one way in, not a second button here (Mark).
        EmptyPanel(title: "Volg een reis",
                   text: "Kreeg je een link van een reis? Tik op Reis volgen en volg de reis, zonder account.")
    }
}
