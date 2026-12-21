import SwiftUI

/*
 * Signing in, short and calm as on Android: the compass in a slowly turning cookie shape, the app's name and one
 * line, then one card with the server (a line you tap to change), the name and the password. An account with an
 * authenticator app gets a second step for its code. Under the card two joined pills: Account maken, and Als gast,
 * which opens the homepage without an account: there the trips someone shared can be followed.
 */
struct LoginView: View {
    /// Opens with Account maken chosen (from a guest's "Account maken").
    var startsOnRegister = false
    /// Why signing in is asked again, e.g. an expired session.
    var notice: String? = nil
    let onDone: () -> Void
    let onGuest: () -> Void
    /// A new account that waits for the server's admin.
    var onPending: () -> Void = {}

    /// Nobody signed in here yet: the server of the share link this person came in through (the trip followed last),
    /// else the one the build was given (never in the repo), else empty. So most people only type name and password.
    @State private var server = LoginView.startServer
    @State private var name = ""
    @State private var password = ""
    @State private var code = ""
    /// No phone at hand: one of the recovery codes instead of the app's code, as on Android and the web.
    @State private var recovery = false
    @State private var showPassword = false
    @State private var mfaToken: String? = Launch.step == "code" ? "preview" : nil
    @State private var busy = false
    @State private var error: String?
    @FocusState private var focus: Field?
    @State private var mode: Mode = Launch.page == "register" ? .register : .login
    @State private var fromGuest = false
    /// The choice as shown while the switch waits for the keyboard to go down.
    @State private var shownChoice: Mode?
    /// Bumped when the choice changes while a field had the keyboard: the page glides back to the top with it,
    /// instead of jumping there in one frame when the shorter half and the leaving keyboard clamp the scroll.
    @State private var toTop = 0
    /// The server is set once and rarely changed: one line to tap, a field only then.
    @State private var editServer = LoginView.startServer.isEmpty

    private static var startServer: String {
        if !Api.shared.base.isEmpty { return Api.shared.base }
        return FollowStore.shared.lastServer ?? ServerAddress.standard
    }

    private enum Field { case server, name, password, code }
    private enum Mode: Hashable { case login, register, guest }

    private var canSubmit: Bool {
        if busy { return false }
        if mfaToken == nil { return !server.trimmingCharacters(in: .whitespaces).isEmpty && !name.trimmingCharacters(in: .whitespaces).isEmpty && !password.isEmpty }
        return code.filter { $0.isLetter || $0.isNumber }.count >= 6
    }

    var body: some View {
        ScrollViewReader { proxy in
        ScrollView {
            VStack(spacing: 0) {
                brand
                    .padding(.top, 36)
                    .padding(.bottom, 28)
                    .id("brand")

                VStack(alignment: .leading, spacing: 0) {
                    // The three ways in, one choice above the other content, as the tabs of a trip page.
                    if mfaToken == nil {
                        // Signing in and making an account are one choice: the card below switches between them.
                        Picker("Hoe wil je verder", selection: Binding(
                            get: { shownChoice ?? (mode == .guest ? Mode.guest : Mode.login) },
                            set: { way in go(way == .guest ? .guest : (mode == .register ? .register : .login)) }
                        )) {
                            Text("Met account").tag(Mode.login)
                            Text("Als gast").tag(Mode.guest)
                        }
                        .pickerStyle(.segmented)
                        .controlSize(.large)
                        .padding(.bottom, 14)
                        .sensoryFeedback(.selection, trigger: mode)
                        .transition(onlyIn)
                    }
                    switch mfaToken == nil ? mode : .login {
                    case .login:
                        VStack(spacing: 0) {
                            card
                            if mfaToken == nil {
                                SwitchLine(question: "Nog geen account?", action: "Account maken") { go(.register) }
                                    .padding(.top, 4)
                                    .transition(onlyIn)
                            }
                        }
                        .id("account")
                        .transition(accountEntry)
                    case .register:
                        VStack(spacing: 0) {
                            RegisterCard(onApproved: onDone, onPending: onPending) { id, anchor in proxy.scrollTo(id, anchor: anchor) }
                            SwitchLine(question: "Heb je al een account?", action: "Inloggen") { go(.login) }
                                .padding(.top, 4)
                        }
                        .transition(accountEntry)
                    case .guest:
                        // As on Android: the new content comes in from the side of the chosen half, every time.
                        guestCard.transition(.asymmetric(insertion: .offset(x: 72).combined(with: .opacity), removal: .identity))
                    }
                }
                .padding(.horizontal, 20)
                .padding(.bottom, 24)
                .animation(.calm, value: mfaToken)
                .animation(.calm, value: mode)
            }
        }
        // A tap on a field lifts the whole card above the keyboard, the button and the line under it included, not
        // only that field (Mark). The server field, when open, makes the card too tall for that: it centres itself.
        .onChange(of: focus) { _, field in
            guard let field else { return }
            DispatchQueue.main.asyncAfter(deadline: .now() + 0.35) {
                withAnimation(.smooth) {
                    if field == .server { proxy.scrollTo(field, anchor: .center) }
                    else { proxy.scrollTo("account", anchor: .bottom) }
                }
            }
        }
        .onChange(of: toTop) { withAnimation(.smooth(duration: 0.38)) { proxy.scrollTo("brand", anchor: .top) } }
        }
        .scrollDismissesKeyboard(.interactively)
        .scrollIndicators(.hidden)
        .scrollBounceBehavior(.basedOnSize)
        .background(Brand.paper)
        // On the code step the way back to the password: a round button top left, in the place and look of the back
        // button of Instellingen, as on Android (Mark). It stays put when the page scrolls up for the keyboard.
        .overlay(alignment: .topLeading) {
            if mfaToken != nil {
                Button {
                    Haptic.tap()
                    withAnimation(.calm) { mfaToken = nil; code = ""; recovery = false; error = nil }
                } label: {
                    Image(systemName: "chevron.left").font(.system(size: 22, weight: .semibold)).frame(width: 30, height: 30)
                }
                .buttonStyle(.glass)
                .buttonBorderShape(.circle)
                .controlSize(.regular)
                .tint(.primary)
                .accessibilityLabel("Terug")
                .padding(.leading, 20)
                .transition(.opacity.combined(with: .scale(scale: 0.85)))
            }
        }
        .onAppear { if startsOnRegister { mode = .register } }
        // Sent here by a share page to download the app: that page copied its link (ShareExtras.tsx), so its server is
        // filled in, as on Android. Read only when the clipboard holds a link, and only while the field is still empty.
        .task {
            guard server.isEmpty else { return }
            let board = UIPasteboard.general
            guard let found = try? await board.detectedPatterns(for: [\.probableWebURL]), found.contains(\.probableWebURL) else { return }
            guard server.isEmpty, let text = board.string, let link = FollowLogic.parseLink(text) else { return }
            // The link may be on an address of its own for sharing: the server says which one is its own.
            let own = (try? await FollowBackend.info(base: link.base, slug: link.slug))?.server
            guard server.isEmpty else { return }
            server = FollowLogic.home(link, server: own).base
            editServer = false
        }
        // An error belongs to what was typed when it came: typing again clears it, as on Android.
        .onChange(of: server) { error = nil }
        .onChange(of: name) { error = nil }
        .onChange(of: password) { error = nil }
    }

    /// The brand on its own: the compass, still, in a soft cookie shape that turns slowly behind it.
    private var brand: some View {
        VStack(spacing: 0) {
            ZStack {
                // The tonal container colour, as Android's primaryContainer: in dark a warm, clear tone instead of the
                // accent at 16 percent, which went a dull brown on the dark page.
                SpinningCookie()
                    .foregroundStyle(ButtonPair.app.tint)
                CompassLogo(size: 58, lineWidth: 2)
            }
            .frame(width: 120, height: 120)
            Text("MarkMySteps")
                .font(.outfit(34, 700))
                .tracking(-0.7)
                .foregroundStyle(Brand.ink)
                .padding(.top, 22)
            Text("Log in op je eigen server om je reizen te zien.")
                .font(.inter(15, 500))
                .foregroundStyle(Brand.inkSoft)
                .multilineTextAlignment(.center)
                .padding(.top, 6)
                .padding(.horizontal, 32)
        }
        .frame(maxWidth: .infinity)
    }

    /// Without an account: what it is for, and the way on.
    /// Sign in and create account share the card: only its content changes. Back from the guest half it comes in
    /// from the left, so the choice always moves the same way (Mark saw it slide only some of the time).
    private var accountEntry: AnyTransition {
        // The half that leaves goes at once: only the new one comes in, the two never stand through each other.
        .asymmetric(insertion: fromGuest ? .offset(x: -72).combined(with: .opacity) : .opacity, removal: .identity)
    }

    /// From the password to the code and back, as between the halves: what leaves goes at once and only the new comes in.
    /// Sliding past each other, the fields of the one ran over the switch and the words of the other.
    private let onlyIn = AnyTransition.asymmetric(insertion: .opacity, removal: .identity)

    private func go(_ next: Mode) {
        // An error belongs to the half it came from.
        error = nil
        // With the keyboard up, it goes down first while the page glides back to the top, and the halves switch
        // after that: a field that left while it still had the focus kept the keyboard over the new half, and the
        // page jumped and then moved again. The choice itself shows at once.
        if focus != nil {
            focus = nil
            shownChoice = next == .guest ? .guest : .login
            toTop += 1
            DispatchQueue.main.asyncAfter(deadline: .now() + 0.3) {
                shownChoice = nil
                switchHalf(next)
            }
        } else {
            switchHalf(next)
        }
    }

    private func switchHalf(_ next: Mode) {
        fromGuest = mode == .guest
        // A fixed time, as on Android: the new half glides in the same way every tap.
        withAnimation(.timingCurve(0.05, 0.7, 0.1, 1, duration: 0.38)) { mode = next }
    }

    private var guestCard: some View {
        EmptyPanel(symbol: "person.crop.circle", title: "Als gast",
                   text: "Volg reizen die met je gedeeld zijn via een link, zonder account.",
                   button: "Verder als gast", buttonSymbol: nil) { Haptic.tap(); onGuest() }
    }

    private var card: some View {
        VStack(alignment: .leading, spacing: 14) {
            Group {
                if mfaToken == nil {
                    VStack(alignment: .leading, spacing: 14) {
                        if editServer {
                            field("Server") {
                                TextField("jouw-server.nl", text: $server)
                                    .keyboardType(.URL)
                                    .textContentType(.URL)
                                    .textInputAutocapitalization(.never)
                                    .focused($focus, equals: .server)
                                    .id(Field.server)
                                    .submitLabel(.next)
                                    .onSubmit { focus = .name }
                            }
                            .transition(.opacity)
                        } else {
                            serverLine.transition(.opacity)
                        }
                        field("Gebruikersnaam of e-mail") {
                            TextField("", text: $name)
                                .keyboardType(.emailAddress)
                                .textContentType(.username)
                                .textInputAutocapitalization(.never)
                                .focused($focus, equals: .name)
                                .id(Field.name)
                                .submitLabel(.next)
                                .onSubmit { focus = .password }
                        }
                        field("Wachtwoord") {
                            HStack(spacing: 6) {
                                Group {
                                    if showPassword { TextField("", text: $password) } else { SecureField("", text: $password) }
                                }
                                .textContentType(.password)
                                .textInputAutocapitalization(.never)
                                .focused($focus, equals: .password)
                                .submitLabel(.go)
                                .onSubmit(submit)
                                Button { showPassword.toggle() } label: {
                                    Image(systemName: showPassword ? "eye" : "eye.slash")
                                        .contentTransition(.symbolEffect(.replace))
                                        .foregroundStyle(Brand.inkSoft)
                                        .frame(width: 36, height: 36)
                                }
                                .buttonStyle(.plain)
                                .accessibilityLabel(showPassword ? "Wachtwoord verbergen" : "Wachtwoord tonen")
                            }
                        }
                    }
                    .transition(onlyIn)
                } else {
                    VStack(alignment: .leading, spacing: 14) {
                        Text(recovery ? "Voer een van je herstelcodes in. Elke code werkt maar één keer." : "Vul de code uit je authenticator-app in.")
                            .font(.inter(15, 500))
                            .foregroundStyle(Brand.inkSoft)
                            .contentTransition(.identity)
                        // The two kinds of code change places at once and at the same height: faded, the words of the
                        // one stood through those of the other.
                        if recovery {
                            // As typed, dashes and all (the server drops them and ignores case); never sent by itself.
                            field("Herstelcode", height: 56) {
                                TextField("XXXX-XXXX-XXXX-XXXX", text: $code)
                                    .keyboardType(.asciiCapable)
                                    .textInputAutocapitalization(.characters)
                                    .focused($focus, equals: .code)
                                    .submitLabel(.go)
                                    .onSubmit(submit)
                                    .onChange(of: code) { _, v in
                                        error = nil
                                        if v.count > 24 { code = String(v.prefix(24)) }
                                    }
                                    .onAppear { focus = .code }
                            }
                            .transition(.identity)
                        } else {
                            // Six boxes, one digit each; six digits sign in by themselves, as on the web.
                            VStack(alignment: .leading, spacing: 6) {
                                Text("Code").font(.outfit(14, 600)).foregroundStyle(Brand.inkSoft).padding(.leading, 6)
                                CodeBoxes(code: $code) { submit() }
                                    // A wrong code empties the boxes and keeps its message until you type again.
                                    .onChange(of: code) { _, v in if !v.isEmpty { error = nil } }
                            }
                            .transition(.identity)
                        }
                    }
                    .transition(onlyIn)
                }
            }

            if let error {
                Label(error, systemImage: "exclamationmark.circle.fill")
                    .font(.inter(14, 600))
                    .foregroundStyle(Brand.danger)
                    .transition(.opacity.combined(with: .move(edge: .top)))
            }

            Button(action: submit) {
                // The label and a small spinner share one fixed box and cross-fade: nothing changes size.
                ZStack {
                    Text(mfaToken == nil ? "Inloggen" : "Bevestigen").font(.outfit(17, 650)).contentTransition(.identity).opacity(busy ? 0 : 1)
                    ProgressView()
                        .controlSize(.small)
                        .tint(.white)
                        .opacity(busy ? 1 : 0)
                }
                .frame(maxWidth: .infinity)
                .frame(height: 22)
                .animation(.easeInOut(duration: 0.2), value: busy)
            }
            .buttonStyle(.borderedProminent)
            .buttonBorderShape(.capsule)
            .controlSize(.large)
            // Stays in its own colour while busy; a second tap is ignored in submit().
            .disabled(!canSubmit && !busy)
            .id("submit")

            // The app's code or a recovery code: under the main button, as on Android and the web (Mark).
            if mfaToken != nil {
                CodeKindLink(recovery: recovery) { recovery.toggle(); code = ""; error = nil }
                    .frame(maxWidth: .infinity)
                    .padding(.vertical, -8)
                    .transition(onlyIn)
            }
        }
        .padding(16)
        .background(Brand.raised, in: .rect(cornerRadius: 26))
        // What comes in moves with the card: the first line stood above it for a moment while the card came up.
        .geometryGroup()
        .animation(.calm, value: mfaToken)
        .animation(.calm, value: error)
        .onAppear { if error == nil, let notice { error = notice } }
    }

    /// The server as one quiet line: what it is, the address, a pencil. A tap turns it into the field.
    private var serverLine: some View {
        Button {
            Haptic.tap()
            withAnimation(.calm) { editServer = true }
            DispatchQueue.main.asyncAfter(deadline: .now() + 0.25) { focus = .server }
        } label: {
            HStack(spacing: 12) {
                Image(systemName: "cloud").font(.system(size: 17, weight: .semibold)).foregroundStyle(Brand.accent)
                    .frame(width: 22)
                VStack(alignment: .leading, spacing: 1) {
                    Text("Server").font(.outfit(12.5, 600)).foregroundStyle(Brand.inkSoft)
                    Text(server.replacingOccurrences(of: "https://", with: "").replacingOccurrences(of: "http://", with: ""))
                        .font(.inter(15, 500)).foregroundStyle(Brand.ink).lineLimit(1).truncationMode(.middle)
                }
                Spacer(minLength: 8)
                Image(systemName: "pencil").font(.system(size: 15, weight: .semibold)).foregroundStyle(Brand.inkSoft)
            }
            .padding(.horizontal, 14)
            .padding(.vertical, 10)
            .background(Brand.sunken, in: .rect(cornerRadius: 18, style: .continuous))
            .contentShape(.rect(cornerRadius: 18))
        }
        .buttonStyle(PressStyle(scale: 0.98))
        .accessibilityLabel("Server: \(server). Wijzigen")
    }

    private func field<Content: View>(_ label: String, height: CGFloat = 50, @ViewBuilder content: () -> Content) -> some View {
        VStack(alignment: .leading, spacing: 6) {
            Text(label).font(.outfit(14, 600)).foregroundStyle(Brand.inkSoft).padding(.leading, 6)
            content()
                .font(.inter(17))
                .autocorrectionDisabled()
                .padding(.leading, 16)
                .padding(.trailing, 8)
                .frame(height: height)
                .background(Brand.sunken, in: .rect(cornerRadius: 16))
        }
    }

    private func submit() {
        guard canSubmit, !busy else { return }
        error = nil
        busy = true
        Task {
            defer { busy = false }
            do {
                if let token = mfaToken {
                    try await Api.shared.loginCode(mfaToken: token, code: code)
                    password = ""; code = ""; recovery = false
                    onDone()
                } else {
                    switch try await Api.shared.login(server: server, identifier: name, password: password) {
                    case .needsCode(let token):
                        withAnimation(.calm) { mfaToken = token }
                        focus = .code
                    case .done:
                        password = ""
                        onDone()
                    }
                }
            } catch let failure as Api.Failure {
                // A wrong code is typed again from the first box, not one digit at a time out of the wrong one.
                if failure.status == 401, mfaToken != nil, !recovery { code = "" }
                error = switch failure.status {
                case 401: mfaToken == nil ? "Naam of wachtwoord klopt niet" : "Die code klopt niet"
                case 429: "Even te vaak geprobeerd, wacht een minuut"
                default: failure.message
                }
            } catch {
                self.error = "Kan de server niet bereiken"
            }
        }
    }
}

/// Material's nine-sided cookie, as a shape: a circle with nine soft bumps.
struct CookieShape: Shape {
    var lobes = 9
    var depth: CGFloat = 0.075

    nonisolated func path(in rect: CGRect) -> Path {
        let c = CGPoint(x: rect.midX, y: rect.midY)
        let outer = min(rect.width, rect.height) / 2
        let steps = 240
        var path = Path()
        for i in 0...steps {
            let t = Double(i) / Double(steps) * 2 * .pi
            // Peaks at the full radius, valleys a little in: (1 - depth) + depth * (1 + cos) / 2.
            let r = outer * ((1 - depth) + depth * (1 + cos(Double(lobes) * t)) / 2)
            let p = CGPoint(x: c.x + r * cos(t - .pi / 2), y: c.y + r * sin(t - .pi / 2))
            if i == 0 { path.move(to: p) } else { path.addLine(to: p) }
        }
        path.closeSubpath()
        return path
    }
}

/// The cookie turning once every 40 seconds, steadily; still under Reduce Motion and in screenshots.
private struct SpinningCookie: View {
    @Environment(\.accessibilityReduceMotion) private var reduceMotion

    var body: some View {
        if reduceMotion || Launch.shot {
            CookieShape()
        } else {
            TimelineView(.animation) { tl in
                let t = tl.date.timeIntervalSinceReferenceDate.truncatingRemainder(dividingBy: 40) / 40
                CookieShape().rotationEffect(.degrees(t * 360))
            }
        }
    }
}

/// "Nog geen account? Account maken": the question and the action as one line, the action an underlined link in the
/// accent colour right after it. Not a button: tried on both phones, and Mark kept the link. The tap target is at least
/// 44 pt high without showing it.
struct SwitchLine: View {
    let question: String
    let action: String
    let onTap: () -> Void

    var body: some View {
        HStack(spacing: 0) {
            Text(question + " ").font(.inter(15, 450)).foregroundStyle(Brand.inkSoft)
            UnderlinedLink(title: action, action: onTap)
        }
        .frame(maxWidth: .infinity)
    }
}
