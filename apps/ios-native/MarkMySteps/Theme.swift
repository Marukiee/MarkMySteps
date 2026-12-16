import CoreText
import SwiftUI
import UIKit

// MARK: Colours

extension UIColor {
    nonisolated convenience init(hex: UInt32, alpha: CGFloat = 1) {
        self.init(
            red: CGFloat((hex >> 16) & 0xFF) / 255,
            green: CGFloat((hex >> 8) & 0xFF) / 255,
            blue: CGFloat(hex & 0xFF) / 255,
            alpha: alpha
        )
    }
}

extension Color {
    init(hex: UInt32, alpha: Double = 1) {
        self.init(uiColor: UIColor(hex: hex, alpha: alpha))
    }

    /// One colour for light and one for dark, resolved by the system.
    init(light: UInt32, dark: UInt32) {
        self.init(uiColor: Color.dynamic(light: light, dark: dark))
    }

    /// Resolved by UIKit on whatever thread renders (SwiftUI resolves colours off the main thread too), so the
    /// provider must not be tied to the main actor.
    nonisolated private static func dynamic(light: UInt32, dark: UInt32) -> UIColor {
        UIColor { @Sendable traits in traits.userInterfaceStyle == .dark ? UIColor(hex: dark) : UIColor(hex: light) }
    }
}

/// The brand tokens of the web app, mapped onto iOS surfaces.
enum Brand {
    /// The logo is always the brand orange, also in dark mode.
    static let logo = Color(hex: 0xE8613C)
    /// The asset itself, not Color.accentColor: iOS dims that one behind an open sheet (the lit button turned grey).
    static let accent = Color("AccentColor")
    /// Warm paper in light (Android's background), the web's dark paper in dark (a normal dark mode, not black).
    static let paper = Color(light: 0xFBF7F2, dark: 0x14181D)
    /// Cards and grouped rows. Never white on the light beige: a deeper warm tone, as Android's surface
    /// containers. No shadows anywhere: tone alone sets them off.
    static let raised = Color(light: 0xF0E8DB, dark: 0x222A33)
    /// Fields, chips and controls inside a card, a step deeper again so they stand off the card.
    static let sunken = Color(light: 0xE5DACA, dark: 0x2E3742)
    static let line = Color(light: 0xDCD1C0, dark: 0x3A444F)
    static let ink = Color(light: 0x1B2530, dark: 0xEEF1F4)
    static let inkSoft = Color(light: 0x5E6B77, dark: 0xA7B2BD)
    /// The red of everything that deletes, stops or went wrong: Android's error colour in light and dark (Mark). The
    /// system's red was too bright to read on the beige.
    static let danger = Color(light: 0xB3261E, dark: 0xF2B8B5)
    /// What stands on a full red button, as Android's onError.
    static let onDanger = Color(light: 0xFFFFFF, dark: 0x601410)
}

// MARK: Fonts

/// The three variable fonts of the web app. They are registered at runtime,
/// because a generated Info.plist cannot list UIAppFonts.
enum Fonts {
    private static var bases: [String: CTFontDescriptor] = [:]
    private static var cache: [String: UIFont] = [:]

    static func register() {
        for (family, file) in [("Outfit", "outfit_var"), ("Inter", "inter_var"), ("Fraunces", "fraunces_var")] {
            guard let url = Bundle.main.url(forResource: file, withExtension: "ttf") else { continue }
            CTFontManagerRegisterFontsForURL(url as CFURL, .process, nil)
            // Keep a descriptor straight from the file, so the weight axis can be set exactly.
            if let list = CTFontManagerCreateFontDescriptorsFromURL(url as CFURL) as? [CTFontDescriptor], let first = list.first {
                bases[family] = first
            }
        }
    }

    /// A font at an exact point on the weight axis (400 regular, 700 bold), grown or shrunk with the text size
    /// of the iPhone (Dynamic Type).
    static func ui(_ family: String, _ size: CGFloat, _ weight: CGFloat, grows: Bool = true) -> UIFont {
        let category = grows ? UIApplication.shared.preferredContentSizeCategory : .large
        let key = "\(family)/\(size)/\(weight)/\(category.rawValue)"
        if let hit = cache[key] { return hit }
        let size = scaled(size, category)
        guard let base = bases[family] else { return .systemFont(ofSize: size) }
        let wght: UInt32 = 0x7767_6874 // 'wght'
        let varied = CTFontDescriptorCreateCopyWithVariation(base, NSNumber(value: wght), weight)
        let font = CTFontCreateWithFontDescriptor(varied, size, nil) as UIFont
        cache[key] = font
        return font
    }

    /// The largest text size the app follows. Past it, in the accessibility sizes, the fixed rows, fields and
    /// buttons would cut words off; the system text and symbols stop here too (`RootView`).
    static let largest = UIContentSizeCategory.extraExtraExtraLarge

    /// A size as the text size asks, the way Apple's own styles grow: body text the most, titles less. The big
    /// figures (the days on a trip card) stay as they are: they are already the largest thing on the screen.
    static func scaled(_ size: CGFloat, _ category: UIContentSizeCategory) -> CGFloat {
        guard size < 40 else { return size }
        let style: UIFont.TextStyle = size <= 12 ? .caption1 : size <= 15 ? .subheadline : size <= 18 ? .body
            : size <= 22 ? .title3 : size <= 28 ? .title1 : .largeTitle
        let traits = UITraitCollection(preferredContentSizeCategory: min(category, largest))
        return UIFontMetrics(forTextStyle: style).scaledValue(for: size, compatibleWith: traits)
    }
}

extension Font {
    /// Headings, titles and big numbers.
    /// `grows: false` for a name inside a tile of a fixed size, as the labels on the map: it stays as it is.
    static func outfit(_ size: CGFloat, _ weight: CGFloat = 600, grows: Bool = true) -> Font {
        Font(Fonts.ui("Outfit", size, weight, grows: grows))
    }
    /// Body text.
    static func inter(_ size: CGFloat, _ weight: CGFloat = 450) -> Font { Font(Fonts.ui("Inter", size, weight)) }
    /// The day headings of the timeline.
    static func fraunces(_ size: CGFloat, _ weight: CGFloat = 560) -> Font { Font(Fonts.ui("Fraunces", size, weight)) }
}

// MARK: Logo

/// The MarkMySteps compass: a circle and the needle, stroked, nothing behind it.
/// The needle can turn on its own about the centre (the globe zoom, the spinner).
struct CompassLogo: View {
    var size: CGFloat = 34
    var color: Color = Brand.logo
    var lineWidth: CGFloat = 2.1
    /// Degrees the needle is turned from its north-east rest.
    var needle: Double = 0

    var body: some View {
        Canvas { ctx, box in
            let s = box.width / 24
            let style = StrokeStyle(lineWidth: lineWidth * s, lineCap: .round, lineJoin: .round)
            ctx.stroke(Path(ellipseIn: CGRect(x: (12 - 9.4) * s, y: (12 - 9.4) * s, width: 18.8 * s, height: 18.8 * s)), with: .color(color), style: style)
            var path = Path()
            path.move(to: CGPoint(x: 16.4 * s, y: 7.6 * s))
            path.addLine(to: CGPoint(x: 13.9 * s, y: 13.9 * s))
            path.addLine(to: CGPoint(x: 7.6 * s, y: 16.4 * s))
            path.addLine(to: CGPoint(x: 10.1 * s, y: 10.1 * s))
            path.closeSubpath()
            let c = CGPoint(x: 12 * s, y: 12 * s)
            let turn = CGAffineTransform(translationX: c.x, y: c.y).rotated(by: needle * .pi / 180).translatedBy(x: -c.x, y: -c.y)
            ctx.stroke(path.applying(turn), with: .color(color), style: style)
        }
        .frame(width: size, height: size)
        .accessibilityHidden(true)
    }
}

/// The app's own loading indicator, as on the web: the needle makes two turns every
/// 2.8 s, winding up and easing off (720t minus 52 sin 4 pi t), resting north-east.
struct CompassSpinner: View {
    var size: CGFloat = 36
    var color: Color = Brand.logo

    var body: some View {
        TimelineView(.animation) { tl in
            let t = tl.date.timeIntervalSinceReferenceDate.truncatingRemainder(dividingBy: 2.8) / 2.8
            CompassLogo(size: size, color: color, needle: 720 * t - 52 * sin(4 * .pi * t))
        }
        .accessibilityLabel("Bezig met laden")
    }
}

// MARK: Motion

/// A block arriving the first time a page shows: up a little and in, a beat after the one above.
struct Arrive: ViewModifier {
    let order: Int
    @State private var shown = Launch.shot
    @Environment(\.accessibilityReduceMotion) private var reduceMotion

    func body(content: Content) -> some View {
        content
            .opacity(shown ? 1 : 0)
            // Under Reduce Motion only the fade, no travel.
            .offset(y: shown || reduceMotion ? 0 : 14)
            .onAppear {
                guard !shown else { return }
                withAnimation(.smooth(duration: 0.45).delay(Double(order) * 0.04)) { shown = true }
            }
    }
}

extension View {
    func arrive(_ order: Int) -> some View { modifier(Arrive(order: order)) }
}

/// Cards dip a little under the finger and settle back without a wobble, as in Apple's own apps.
struct PressStyle: ButtonStyle {
    var scale: CGFloat = 0.98
    func makeBody(configuration: Configuration) -> some View {
        configuration.label
            .scaleEffect(configuration.isPressed ? scale : 1)
            .animation(.smooth(duration: 0.22), value: configuration.isPressed)
    }
}

extension View {
    /// Focuses a sheet's field once the sheet stands, so the keyboard then lifts it. Opened together, the keyboard
    /// was quicker and the sheet came up behind it for a moment, its lower part hidden (Mark).
    func focusOnceUp(_ focus: FocusState<Bool>.Binding, if wanted: @escaping () -> Bool = { true }) -> some View {
        task {
            try? await Task.sleep(for: .seconds(0.45))
            if wanted() { focus.wrappedValue = true }
        }
    }
}

extension Animation {
    /// The app's one motion for content changes: Apple's smooth spring, no overshoot.
    static let calm = Animation.smooth(duration: 0.32)
}

/// Light, tasteful taps: a selection that changes, a switch, a pull to an action. Never on scrolling.
enum Haptic {
    static func tap() { UIImpactFeedbackGenerator(style: .light).impactOccurred() }
    static func select() { UISelectionFeedbackGenerator().selectionChanged() }
    /// Past the end of a range, or something that cannot be done here: a short firm knock that says no.
    static func reject() { UIImpactFeedbackGenerator(style: .rigid).impactOccurred(intensity: 0.75) }
}

// MARK: Text helpers

enum Format {
    static let dutch = Locale(identifier: "nl_NL")

    /// A country code as its Dutch name, as Android and the web say it: Apple's "China, vasteland" is plain China.
    nonisolated static func country(_ code: String) -> String {
        knownCountry(code) ?? code.uppercased()
    }

    /// The same, or nil for a code no country has.
    nonisolated static func knownCountry(_ code: String) -> String? {
        let upper = code.uppercased()
        return upper == "CN" ? "China" : Locale(identifier: "nl_NL").localizedString(forRegionCode: upper)
    }
    static let monthsShort = ["jan", "feb", "mrt", "apr", "mei", "jun", "jul", "aug", "sep", "okt", "nov", "dec"]
    static let monthsLong = ["januari", "februari", "maart", "april", "mei", "juni", "juli", "augustus", "september", "oktober", "november", "december"]

    /// 6616 becomes "6.616", as written in the Netherlands.
    static func number(_ n: Int) -> String { n.formatted(.number.locale(dutch)) }

    static func km(_ n: Int) -> String { "\(number(n)) km" }

    /// The word with soft hyphens where Dutch may break it, so a narrow tile breaks a long name with a hyphen
    /// ("Saltsjö-baden") instead of leaving "en" on a line of its own.
    static func hyphenated(_ text: String) -> String {
        let ns = text as NSString
        let locale = Locale(identifier: "nl") as CFLocale
        var out = ""
        var cut = Set<Int>()
        var i = ns.length
        while i > 0 {
            let at = CFStringGetHyphenationLocationBeforeIndex(ns as CFString, i, CFRange(location: 0, length: ns.length), 0, locale, nil)
            if at == kCFNotFound || at <= 0 { break }
            cut.insert(at)
            i = at
        }
        for k in 0..<ns.length {
            if cut.contains(k) { out += "\u{00AD}" }
            out += ns.substring(with: NSRange(location: k, length: 1))
        }
        return out
    }

    static func shortMonth(_ month: String) -> String {
        if let i = monthsLong.firstIndex(of: month) { return monthsShort[i] }
        return String(month.prefix(3))
    }

    static var calendar: Calendar {
        var c = Calendar(identifier: .gregorian)
        c.timeZone = TimeZone(identifier: "UTC")!
        return c
    }

    /// "Dinsdag 4 december"
    static func dayHeading(_ date: Date) -> String {
        let f = DateFormatter()
        f.locale = dutch
        f.timeZone = TimeZone(identifier: "UTC")
        f.dateFormat = "EEEE d MMMM"
        let s = f.string(from: date)
        return s.prefix(1).uppercased() + s.dropFirst()
    }

    /// "4 t/m 12 dec", with the year when asked; never with a dash.
    static func range(_ a: Date, _ b: Date, withYear: Bool) -> String {
        let c = calendar
        let da = c.component(.day, from: a), db = c.component(.day, from: b)
        let ma = c.component(.month, from: a), mb = c.component(.month, from: b)
        let end = "\(db) \(monthsShort[mb - 1])" + (withYear ? " \(c.component(.year, from: b))" : "")
        // One day is that day, not "6 t/m 6 feb".
        if c.isDate(a, inSameDayAs: b) { return end }
        return ma == mb ? "\(da) t/m \(end)" : "\(da) \(monthsShort[ma - 1]) t/m \(end)"
    }

    /// "1 dag", "5 dagen".
    static func days(_ n: Int) -> String { n == 1 ? "1 dag" : "\(n) dagen" }

    static func shortDay(_ d: Date) -> String {
        let c = calendar
        return "\(c.component(.day, from: d)) \(monthsShort[c.component(.month, from: d) - 1])"
    }
}

// MARK: Flags

/// A flat flag from the web's own set (Assets: Flags/<code>), 4:3 with softly rounded
/// corners and a hairline edge so white flags do not dissolve. The emoji only when a
/// country has no file.
struct FlagView: View {
    /// An emoji flag ("🇳🇱") or a two-letter code ("NL").
    let flag: String
    var height: CGFloat = 15

    private var code: String? {
        let scalars = flag.unicodeScalars.filter { (0x1F1E6...0x1F1FF).contains($0.value) }
        if scalars.count == 2 {
            return String(scalars.compactMap { Unicode.Scalar($0.value - 0x1F1E6 + 97) }.map(Character.init))
        }
        return flag.count == 2 ? flag.lowercased() : nil
    }

    var body: some View {
        if let code, UIImage(named: "Flags/\(code)") != nil {
            let radius = height * 0.17
            Image("Flags/\(code)")
                .resizable()
                .aspectRatio(4 / 3, contentMode: .fill)
                .frame(width: height * 4 / 3, height: height)
                .clipShape(.rect(cornerRadius: radius))
                .overlay { RoundedRectangle(cornerRadius: radius).strokeBorder(.black.opacity(0.1), lineWidth: 0.5) }
                .accessibilityHidden(true)
        } else {
            Text(flag).font(.system(size: height)).accessibilityHidden(true)
        }
    }
}

// MARK: Locked controls

/// Something you cannot change here (you are a guest, or only the organiser may): the control shows grey, and only a
/// tap on it says why, with a soft knock. Never a standing warning under it. `nil` leaves the control as it is.
struct LockedExplained: ViewModifier {
    let reason: String?
    var title = "Niet aan te passen"
    @State private var asked = false

    func body(content: Content) -> some View {
        content
            .disabled(reason != nil)
            .overlay {
                if reason != nil {
                    Color.clear
                        .contentShape(.rect)
                        .onTapGesture { Haptic.reject(); asked = true }
                }
            }
            .alert(title, isPresented: $asked) { Button("OK", role: .cancel) {} } message: { Text(reason ?? "") }
    }
}

extension View {
    func locked(_ reason: String?, title: String = "Niet aan te passen") -> some View {
        modifier(LockedExplained(reason: reason, title: title))
    }
}

// MARK: Colour instead of darker

/// Standing out by colour, not by darkness (Mark, all apps): a tile, chip or button that has to read better gets
/// a light, lively tint of a colour with a deep ink of the same hue, never a darker beige under dark text. The same
/// sums as Vibe.kt on Android and .cover-toned on the web.
enum Vibe {
    /// The cover's colour to tint with, or `fallback` when the cover is nearly grey (its hue would be noise).
    static func toneOf(_ cover: Color?, fallback: Color) -> Color {
        guard let cover, hsl(cover).s >= 0.12 else { return fallback }
        return cover
    }

    /// The cover's hue at one fixed lightness, for a card to be tinted with: a dark cover then never makes the card
    /// darker, and a pale one never washes it out. Colour, not darker.
    static func flat(_ base: Color) -> Color {
        let (h, s, _) = hsl(base)
        return Color(uiColor: color(h, min(max(s, 0.5), 0.9), 0.55))
    }

    /// A light, saturated tint and a deep ink of the same hue, each its own colour in light and dark.
    static func pair(_ base: Color) -> ButtonPair {
        let (h, s0, _) = hsl(base)
        let s = min(max(s0, 0.55), 0.9)
        let tint = dynamic(light: color(h, s, 0.89), dark: color(h, s * 0.6, 0.22))
        let ink = dynamic(light: color(h, min(s + 0.1, 0.85), 0.25), dark: color(h, s, 0.84))
        return ButtonPair(tint: Color(uiColor: tint), ink: Color(uiColor: ink))
    }

    /// A step livelier than [pair]'s light tint: a clear colour of the same hue that stands off a beige card, with a
    /// deep ink. For a control that has to be seen on a card, such as the nights stepper, where the light tint melted
    /// into the card (Mark). More colour, never a darker grey. `tint` is the page's tint; only its hue and strength count.
    static func strong(_ tint: Color) -> ButtonPair {
        let (h, s0, _) = hsl(tint)
        let s = min(max(s0, 0.5), 0.85)
        // A warm cover is the beige card's own hue: there it gets more colour, or it melts into the card again
        // (Grado, Mark). 1 at an orange brown, nothing from yellow green or pink on.
        let near = max(0, cos((h - 30) * .pi / 180))
        let fill = dynamic(light: color(h, min(s + 0.25 * near, 0.9), 0.78 - 0.04 * near), dark: color(h, s * 0.7, 0.3))
        let ink = dynamic(light: color(h, min(s + 0.1, 0.9), 0.2), dark: color(h, s, 0.88))
        return ButtonPair(tint: Color(uiColor: fill), ink: Color(uiColor: ink))
    }

    /// What the map's ground leans towards for a cover colour (Mark): its hue, light on a light map and deep on a
    /// dark one, so the map keeps its brightness and only its temperature follows the photo. The same sums as
    /// GroundTint.kt and mapTint.ts; laid over the ground at `groundAmount`.
    static func ground(_ base: Color) -> Color {
        let (h, s, _) = hsl(base)
        return Color(uiColor: dynamic(light: color(h, min(max(s, 0.45), 0.75), 0.82), dark: color(h, min(max(s, 0.35), 0.6), 0.2)))
    }

    /// How far the ground moves towards the cover's colour: enough to feel, not to colour the map in.
    static let groundAmount = 0.16

    /// Resolved by UIKit off the main thread too, so the provider must not be tied to the main actor.
    nonisolated private static func dynamic(light: UIColor, dark: UIColor) -> UIColor {
        UIColor { $0.userInterfaceStyle == .dark ? dark : light }
    }

    private static func hsl(_ c: Color) -> (h: CGFloat, s: CGFloat, l: CGFloat) {
        var r: CGFloat = 0, g: CGFloat = 0, b: CGFloat = 0, a: CGFloat = 0
        UIColor(c).resolvedColor(with: UITraitCollection(userInterfaceStyle: .light)).getRed(&r, green: &g, blue: &b, alpha: &a)
        let mx = max(r, g, b), mn = min(r, g, b), l = (mx + mn) / 2, d = mx - mn
        guard d > 0 else { return (0, 0, l) }
        let s = d / (1 - abs(2 * l - 1))
        var h: CGFloat = mx == r ? (g - b) / d : mx == g ? (b - r) / d + 2 : (r - g) / d + 4
        h *= 60
        if h < 0 { h += 360 }
        return (h, s, l)
    }

    private static func color(_ h: CGFloat, _ s: CGFloat, _ l: CGFloat) -> UIColor {
        let c = (1 - abs(2 * l - 1)) * s
        let x = c * (1 - abs((h / 60).truncatingRemainder(dividingBy: 2) - 1))
        let m = l - c / 2
        let (r, g, b): (CGFloat, CGFloat, CGFloat) = switch h {
        case ..<60: (c, x, 0)
        case ..<120: (x, c, 0)
        case ..<180: (0, c, x)
        case ..<240: (0, x, c)
        case ..<300: (x, 0, c)
        default: (c, 0, x)
        }
        return UIColor(red: r + m, green: g + m, blue: b + m, alpha: 1)
    }
}

/// The light, lively colour of buttons and chips with the ink on it.
struct ButtonPair: Equatable {
    var tint: Color
    var ink: Color
    /// The app's own pair (Android's primaryContainer); a trip's page hands down its cover's instead.
    static let app = ButtonPair(tint: Color(light: 0xFFDBCF, dark: 0x5A2717), ink: Color(light: 0x7A2610, dark: 0xFFDBCE))
}

/// A secondary button next to a primary one: the lively tonal pair (tint with its deep ink), a capsule.
/// A second button next to a main one (Niet nu, Later), in the look of the unselected Routeplanner tab: a calm
/// beige a step deeper than what it sits on, with grey-blue text (Mark). The pale peach melted into the beige.
struct TonalButtonStyle: ButtonStyle {
    var fill = true
    var height: CGFloat = 44

    func makeBody(configuration: Configuration) -> some View {
        configuration.label
            .foregroundStyle(Brand.inkSoft)
            .frame(maxWidth: fill ? .infinity : nil)
            .padding(.horizontal, 18)
            .frame(minHeight: height)
            .background(Brand.sunken, in: .capsule)
            .contentShape(.capsule)
            .scaleEffect(configuration.isPressed ? 0.97 : 1)
            .animation(.smooth(duration: 0.18), value: configuration.isPressed)
    }
}

/// A dangerous action that is not the main one of its screen (Uitzetten, Verbreken, Stop tracking): red words in a red
/// outline, as Android's QuietDangerButton. On a light red fill the pill could hardly be told from the card (Mark).
struct DangerButtonStyle: ButtonStyle {
    var height: CGFloat = 52

    func makeBody(configuration: Configuration) -> some View {
        configuration.label
            .foregroundStyle(Brand.danger)
            .frame(maxWidth: .infinity)
            .padding(.horizontal, 18)
            .frame(minHeight: height)
            .overlay { Capsule().strokeBorder(Brand.danger.opacity(0.7), lineWidth: 1.5) }
            .contentShape(.capsule)
            .scaleEffect(configuration.isPressed ? 0.97 : 1)
            .animation(.smooth(duration: 0.18), value: configuration.isPressed)
    }
}

/// An action as a real button, never a bare line of coloured text in a list (Mark): the main one full in the
/// brand colour, a second one in the look of the unselected Routeplanner tab, a dangerous one in red (full when it
/// is what the screen is for, an outline when it sits beside others). All as tall as the main button.
struct ActionButton: View {
    enum Kind { case main, second, danger, dangerMain }

    let title: String
    var systemImage: String?
    var kind: Kind = .main
    var busy = false
    var enabled = true
    let action: () -> Void

    var body: some View {
        // In a list the line under its row runs from the card's edge, as the others: it started at the words.
        button.alignmentGuide(.listRowSeparatorLeading) { d in d[.leading] }
    }

    @ViewBuilder private var button: some View {
        switch kind {
        case .main:
            Button(action: action) { label(spinner: .white) }
                .buttonStyle(.borderedProminent)
                .buttonBorderShape(.capsule)
                .controlSize(.large)
                // Always the app's orange, as on Android: white on a trip's own colour is too faint on many of them.
                .tint(Brand.accent)
                .disabled(!enabled)
        case .dangerMain:
            Button(action: action) {
                // Its own words on the red: in dark the red is light, and the system kept them white on it.
                label(spinner: Brand.onDanger).foregroundStyle(enabled ? Brand.onDanger : Color(.tertiaryLabel))
            }
                .buttonStyle(.borderedProminent)
                .buttonBorderShape(.capsule)
                .controlSize(.large)
                .tint(Brand.danger)
                .disabled(!enabled)
        case .second:
            Button(action: action) { label(spinner: Brand.inkSoft) }
                .buttonStyle(TonalButtonStyle(height: 52))
                .disabled(!enabled)
                .opacity(enabled ? 1 : 0.5)
        case .danger:
            Button(role: .destructive, action: action) { label(spinner: Brand.danger) }
                .buttonStyle(DangerButtonStyle())
                .disabled(!enabled)
                .opacity(enabled ? 1 : 0.5)
        }
    }

    private func label(spinner: Color) -> some View {
        ZStack {
            IconText(title, systemImage: systemImage)
            .font(.outfit(17, 650))
            .lineLimit(1)
            .minimumScaleFactor(0.8)
            .opacity(busy ? 0 : 1)
            ProgressView().controlSize(.small).tint(spinner).opacity(busy ? 1 : 0)
        }
        .frame(maxWidth: .infinity)
        .frame(minHeight: 22)
        .animation(.easeInOut(duration: 0.2), value: busy)
    }
}

/// An icon and its words on a button. Not a Label: in a form that puts the icon a list row's width away from the words.
struct IconText: View {
    let title: String
    let systemImage: String?

    init(_ title: String, systemImage: String?) {
        self.title = title
        self.systemImage = systemImage
    }

    var body: some View {
        HStack(spacing: 8) {
            if let systemImage { Image(systemName: systemImage).contentTransition(.symbolEffect(.replace)).accessibilityHidden(true) }
            Text(title)
        }
    }
}

/// A small second button beside or under what it belongs to (Kopieer, Genereer, Opnieuw): the same quiet beige as
/// the large one, never the pale orange of the system's bordered button (Mark).
struct SmallActionButton: View {
    let title: String
    /// The longest it can say, where its words change: it keeps that width, so nothing beside it moves.
    var longest: String?
    var height: CGFloat = 36
    let action: () -> Void

    var body: some View {
        Button(action: action) {
            ZStack {
                if let longest { Text(longest).hidden() }
                // New words stand in their place at once, without sliding or fading over the old ones.
                Text(title).id(title).transition(.identity)
            }
            .font(.outfit(15, 600)).lineLimit(1)
        }
        .buttonStyle(TonalButtonStyle(fill: false, height: height))
        .fixedSize(horizontal: true, vertical: false)
    }
}

/// Switches between the app's code and a recovery code: an underlined link, as on Android and the web. Mark tried it as
/// a button and kept the link. When signing in it stands in the card under the main button, in Account under the field.
struct CodeKindLink: View {
    let recovery: Bool
    let onToggle: () -> Void

    var body: some View {
        UnderlinedLink(title: recovery ? "Code uit de app gebruiken" : "Herstelcode gebruiken", action: onToggle)
    }
}

private extension UIResponder {
    private static weak var found: UIResponder?
    /// The text field being typed in.
    static var typing: UITextField? {
        found = nil
        UIApplication.shared.sendAction(#selector(reportTyping), to: nil, from: nil, for: nil)
        return found as? UITextField
    }
    @objc private func reportTyping() { UIResponder.found = self }
}

/// Set by a field whose name did not fit: how long it may be.
private struct NameTooLong: PreferenceKey {
    static let defaultValue: Int? = nil
    static func reduce(value: inout Int?, nextValue: () -> Int?) { value = value ?? nextValue() }
}

/// A name being typed stops at its limit. Nothing says so beforehand, no count either: that read as a length you had to
/// reach (Mark). Only when more is typed or pasted than fits does `nameLimitNote` say how long it may be, until it is
/// shorter again. Only while typing: a longer name from before, filled in by the app, stays as it is.
private struct LimitedName: ViewModifier {
    @Binding var text: String
    let max: Int
    @FocusState private var typing: Bool
    @State private var tooLong = false

    func body(content: Content) -> some View {
        content
            .focused($typing)
            .onChange(of: text) { old, new in
                guard typing else { return }
                let fitted = NameLimit.fit(new, after: old, max: max)
                guard fitted != new else {
                    if new.count < max { tooLong = false }
                    return
                }
                tooLong = true
                // A field given other text puts its cursor at the end; it goes back to what it stood in front of.
                let field = UIResponder.typing
                let behind = field.flatMap { f in f.selectedTextRange.map { f.offset(from: $0.end, to: f.endOfDocument) } }
                text = fitted
                DispatchQueue.main.async {
                    guard let field, let behind, let at = field.position(from: field.endOfDocument, offset: -behind) else { return }
                    field.selectedTextRange = field.textRange(from: at, to: at)
                }
            }
            .onChange(of: typing) { if !typing { tooLong = false } }
            .preference(key: NameTooLong.self, value: tooLong ? max : nil)
    }
}

/// Under the box of a name field: "Maximaal 20 tekens", when what was typed did not fit.
private struct NameLimitNote: ViewModifier {
    let inset: CGFloat
    @State private var max: Int?

    func body(content: Content) -> some View {
        VStack(alignment: .leading, spacing: 6) {
            content
            if let max {
                Text("Maximaal \(max) tekens").font(.inter(13, 500)).foregroundStyle(Brand.inkSoft).padding(.leading, inset)
                    .transition(.asymmetric(insertion: .opacity, removal: .identity))
            }
        }
        .onPreferenceChange(NameTooLong.self) { new in
            if max == nil, let new { UIAccessibility.post(notification: .announcement, argument: "Maximaal \(new) tekens") }
            withAnimation(.calm) { max = new }
        }
    }
}

extension View {
    /// On a field for a name; `text` is what the field holds.
    func nameLimit(_ text: Binding<String>, _ max: Int) -> some View { modifier(LimitedName(text: text, max: max)) }
    /// On the box round such a field: room under it for the one line that says it is too long.
    func nameLimitNote(inset: CGFloat = 6) -> some View { modifier(NameLimitNote(inset: inset)) }
}

/// A small way aside from what a card is for (Account maken, Herstelcode gebruiken): an underlined link in the accent
/// colour. The tap target is at least 44 pt high without showing it.
struct UnderlinedLink: View {
    let title: String
    let action: () -> Void

    var body: some View {
        Button {
            Haptic.tap()
            withAnimation(.calm) { action() }
        } label: {
            // New words stand in their place at once, without fading over the old ones.
            Text(title).id(title).transition(.identity)
                .font(.inter(15, 600)).underline().foregroundStyle(Brand.accent)
                .frame(minHeight: 44)
                .contentShape(.rect)
        }
        .buttonStyle(.plain)
    }
}

extension EnvironmentValues {
    /// Round buttons and chips take this pair: the app's, or on a trip's page the tint of its cover.
    @Entry var buttonPair: ButtonPair = .app
}

extension UIColor {
    /// One colour for light and one for dark, for UIKit appearance settings. Built outside the main actor: in
    /// MarkMyStepsApp.init a provider closure inherited MainActor isolation, and UIKit resolving it on a
    /// background thread (a segmented control drawn in a sheet's snapshot) stops the app, as Vibe.pair did.
    nonisolated static func lightDark(_ light: UInt32, _ dark: UInt32) -> UIColor {
        UIColor { @Sendable traits in traits.userInterfaceStyle == .dark ? UIColor(hex: dark) : UIColor(hex: light) }
    }
}


/// Weather (Open-Meteo) and place names (Photon), asked through your own server first (Mark): the phone then only talks
/// to your server, which keeps the answers, so the places and days of a trip do not go to third parties and nothing is
/// asked twice. When the server does not answer (down, an older version) the address is asked directly, as before.
enum Relay {
    static let routes: [(upstream: String, relay: String)] = [
        ("https://api.open-meteo.com/v1/forecast", "/api/proxy/weather/forecast"),
        ("https://archive-api.open-meteo.com/v1/archive", "/api/proxy/weather/archive"),
        ("https://photon.komoot.io/api/", "/api/proxy/places/search"),
        ("https://photon.komoot.io/reverse", "/api/proxy/places/reverse"),
    ]

    /// The answer; throws when neither your server nor the service answered.
    static func data(_ url: URL, timeout: TimeInterval = 8) async throws -> Data {
        if let viaServer = await Api.shared.viaServer(url.absoluteString) { return viaServer }
        var req = URLRequest(url: url, timeoutInterval: timeout)
        req.setValue("application/json", forHTTPHeaderField: "Accept")
        let (data, response) = try await URLSession.shared.data(for: req)
        guard let code = (response as? HTTPURLResponse)?.statusCode, (200..<300).contains(code) else {
            throw Api.Failure(message: url.host() ?? "service")
        }
        return data
    }
}
