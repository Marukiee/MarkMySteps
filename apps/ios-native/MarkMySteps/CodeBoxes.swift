import SwiftUI
import UIKit

/*
 * The code of an authenticator app as six boxes, one digit each, so it is plain that six digits are asked (Mark).
 * A digit moves on to the next box; backspace in an empty box goes back and clears that one. A pasted or filled-in
 * code (Wachtwoorden and other managers, the code above the keyboard) is spread over all six, whatever box it
 * landed in: spaces and other signs dropped, the first six digits kept. The same boxes as on Android.
 */
struct CodeBoxes: View {
    /// The digits typed so far, in order; six when complete.
    @Binding var code: String
    /// The first empty box takes the keyboard when the boxes appear. Off where another field comes first.
    var autoFocus = true
    /// Six digits in: the screen may go on by itself.
    var onComplete: () -> Void = {}

    @State private var slots: [Character?] = Array(repeating: nil, count: 6)
    @State private var focused: Int?
    @State private var fields = CodeFieldRefs()

    private var joined: String { String(slots.compactMap { $0 }) }

    var body: some View {
        HStack(spacing: 8) {
            ForEach(0..<6, id: \.self) { i in
                DigitBox(index: i, digit: slots[i], refs: fields,
                         onType: { type($0, at: i) }, onDelete: { delete(at: i) }, onFocus: { focused = $0 ? i : (focused == i ? nil : focused) })
                    .frame(maxWidth: .infinity)
                    .frame(height: 56)
                    .background(Brand.sunken, in: .rect(cornerRadius: 14))
                    // The box being typed in: a ring of the brand colour, moved at once, without a fade.
                    .overlay {
                        if focused == i { RoundedRectangle(cornerRadius: 14).strokeBorder(Brand.accent, lineWidth: 2) }
                    }
            }
        }
        .accessibilityElement(children: .contain)
        .accessibilityLabel("Code van 6 cijfers")
        .onAppear {
            slots = Self.slots(from: code)
            // Once the boxes stand, the first empty one takes the keyboard.
            guard autoFocus else { return }
            Task { try? await Task.sleep(for: .seconds(0.35)); fields.focus(slots.firstIndex(where: { $0 == nil }) ?? 5) }
        }
        // Emptied from outside (a wrong code, back to the password): the boxes follow.
        .onChange(of: code) { _, now in
            if now != joined {
                slots = Self.slots(from: now)
                if now.isEmpty && focused != nil { fields.focus(0) }
            }
        }
    }

    private static func slots(from text: String) -> [Character?] {
        let digits = Array(text.filter { $0.isASCII && $0.isNumber }.prefix(6))
        return (0..<6).map { $0 < digits.count ? digits[$0] : nil }
    }

    private func type(_ text: String, at i: Int) {
        let digits = text.filter { $0.isASCII && $0.isNumber }
        guard let first = digits.first else { return }
        if digits.count > 1 {
            // Pasted or filled in: the whole code, from the first box on.
            slots = Self.slots(from: digits)
            fields.focus(min(digits.count, 6) - 1)
        } else {
            slots[i] = first
            if i < 5 { fields.focus(i + 1) }
        }
        code = joined
        if slots.allSatisfy({ $0 != nil }) { onComplete() }
    }

    private func delete(at i: Int) {
        if slots[i] != nil {
            slots[i] = nil
        } else if i > 0 {
            slots[i - 1] = nil
            fields.focus(i - 1)
        }
        code = joined
    }
}

/// The six text fields, to hand the keyboard on from one to the next without it going down in between.
final class CodeFieldRefs {
    private var fields: [Int: WeakField] = [:]

    private struct WeakField { weak var field: UITextField? }

    func set(_ field: UITextField, at index: Int) { fields[index] = WeakField(field: field) }

    /// At once, not on the next turn: a digit typed fast after the last one went into the same box and replaced it.
    func focus(_ index: Int) {
        fields[index]?.field?.becomeFirstResponder()
    }
}

/// One box: a UIKit field, because SwiftUI does not tell a backspace in an empty field.
private struct DigitBox: UIViewRepresentable {
    let index: Int
    let digit: Character?
    let refs: CodeFieldRefs
    let onType: (String) -> Void
    let onDelete: () -> Void
    let onFocus: (Bool) -> Void

    func makeCoordinator() -> Coordinator { Coordinator(self) }

    func makeUIView(context: Context) -> DigitTextField {
        let field = DigitTextField()
        field.delegate = context.coordinator
        field.keyboardType = .numberPad
        field.textContentType = .oneTimeCode
        field.textAlignment = .center
        field.font = Fonts.ui("Outfit", 24, 650)
        field.textColor = UIColor(Brand.ink)
        field.autocorrectionType = .no
        field.spellCheckingType = .no
        field.smartInsertDeleteType = .no
        field.accessibilityLabel = "Cijfer \(index + 1) van 6"
        field.setContentHuggingPriority(.defaultLow, for: .horizontal)
        field.setContentCompressionResistancePriority(.defaultLow, for: .horizontal)
        field.onDelete = { [weak coordinator = context.coordinator] in coordinator?.parent.onDelete() }
        refs.set(field, at: index)
        return field
    }

    func updateUIView(_ field: DigitTextField, context: Context) {
        context.coordinator.parent = self
        let text = digit.map(String.init) ?? ""
        if field.text != text { field.text = text }
    }

    final class Coordinator: NSObject, UITextFieldDelegate {
        var parent: DigitBox

        init(_ parent: DigitBox) { self.parent = parent }

        func textFieldDidBeginEditing(_ textField: UITextField) { parent.onFocus(true) }
        func textFieldDidEndEditing(_ textField: UITextField) { parent.onFocus(false) }

        /// Every change goes through the boxes: a digit, or a whole pasted code; other signs are left out. The
        /// keyboard's backspace in a filled box comes here as an empty string, in an empty box as `deleteBackward`.
        func textField(_ textField: UITextField, shouldChangeCharactersIn range: NSRange, replacementString string: String) -> Bool {
            if string.isEmpty { parent.onDelete() } else { parent.onType(string) }
            return false
        }
    }
}

/// A box without a cursor or selection of its own (the ring shows where you type), whose only menu item is Plak.
final class DigitTextField: UITextField {
    var onDelete: (() -> Void)?

    override func deleteBackward() { onDelete?() }
    override func caretRect(for position: UITextPosition) -> CGRect { .zero }
    override func selectionRects(for range: UITextRange) -> [UITextSelectionRect] { [] }
    override func canPerformAction(_ action: Selector, withSender sender: Any?) -> Bool {
        action == #selector(paste(_:))
    }
}
