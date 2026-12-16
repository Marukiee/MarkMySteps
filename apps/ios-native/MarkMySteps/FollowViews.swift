import SwiftUI

/// "Link gekopieerd?": the same head as the invitation and one button as wide as the sheet. It is the system's paste
/// button, so the clipboard is only read when it is tapped.
struct FollowClipboardSheet: View {
    let flow: FollowFlow
    /// The sheet is as tall as what is on it.
    @State private var height: CGFloat = 150
    /// As far from the edge at the bottom as at the sides.
    private static let edge: CGFloat = 22

    var body: some View {
        VStack(spacing: 18) {
            SheetHead(title: "Link gekopieerd?", text: "Plak hem om de reis te volgen.", close: "Niet nu") { flow.dismissClipboard() }
            WidePasteButton { flow.pasted($0) }.frame(height: 50)
        }
        .padding(.top, Self.edge)
        .fixedSize(horizontal: false, vertical: true)
        .onGeometryChange(for: CGFloat.self) { $0.size.height } action: { height = $0 }
        .padding(.horizontal, Self.edge)
        // Never taller than the sheet, so it hangs from the top instead of sticking out above and below.
        .frame(minHeight: 0, maxHeight: .infinity, alignment: .top)
        .ignoresSafeArea(.container, edges: .bottom)
        .modifier(SheetHeight(height: height + Self.edge - SheetHeight.homeBar))
        .presentationBackground(Brand.paper)
    }
}

/// The system's paste button as wide as it is given: SwiftUI's own keeps to its words, which left a small button alone in
/// the middle. The words and the icon stay the system's.
private struct WidePasteButton: UIViewRepresentable {
    let onPaste: ([NSItemProvider]) -> Void

    func makeUIView(context: Context) -> Holder { Holder(onPaste: onPaste) }
    func updateUIView(_ view: Holder, context: Context) { view.onPaste = onPaste }
    func sizeThatFits(_ proposal: ProposedViewSize, uiView: Holder, context: Context) -> CGSize? {
        CGSize(width: proposal.width ?? 200, height: proposal.height ?? 50)
    }

    final class Holder: UIView {
        var onPaste: ([NSItemProvider]) -> Void
        private let control: UIPasteControl

        init(onPaste: @escaping ([NSItemProvider]) -> Void) {
            self.onPaste = onPaste
            let look = UIPasteControl.Configuration()
            look.baseBackgroundColor = UIColor(Brand.accent)
            look.baseForegroundColor = .white
            look.cornerStyle = .capsule
            look.displayMode = .iconAndLabel
            control = UIPasteControl(configuration: look)
            super.init(frame: .zero)
            pasteConfiguration = UIPasteConfiguration(acceptableTypeIdentifiers: ["public.url", "public.plain-text"])
            control.target = self
            addSubview(control)
        }

        @available(*, unavailable) required init?(coder: NSCoder) { fatalError() }

        override func layoutSubviews() {
            super.layoutSubviews()
            control.frame = bounds
        }

        override func paste(itemProviders: [NSItemProvider]) { onPaste(itemProviders) }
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
