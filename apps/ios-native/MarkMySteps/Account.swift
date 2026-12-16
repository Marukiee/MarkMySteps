import CoreImage.CIFilterBuiltins
import PhotosUI
import SwiftUI

/*
 * Your account in the app, as the web and Android have it: the profile photo, your name and username (with a
 * check whether the name is free), your password, and two-step verification with a QR code and recovery codes.
 * Signing out sits at the bottom and asks first.
 */
struct AccountPage: View {
    let onSignIn: () -> Void
    @Environment(Store.self) private var store
    @State private var account = SettingsRemote.Account()
    @State private var name = ""
    @State private var username = ""
    @State private var free: Bool?
    @State private var checking = false
    @State private var profileNote: (String, Bool)?
    @State private var savingProfile = false
    @State private var photo: PhotosPickerItem?
    @State private var photoBusy = false
    @State private var photoNote: (String, Bool)?
    @State private var faceFrame = FaceFrame()
    @State private var confirmRemovePhoto = false
    @State private var choosingPhoto = false
    @State private var current = ""
    @State private var new = ""
    @State private var repeatNew = ""
    @State private var passwordNote: (String, Bool)?
    @State private var savingPassword = false
    @State private var twoFactor: SettingsRemote.TwoFactor?
    @State private var twoFactorFlow: TwoFactorFlow?
    @State private var confirmSignOut = false
    @State private var confirmDelete = false
    @State private var deletePassword = ""
    @State private var deleteNote: String?
    @State private var deleting = false
    @State private var loaded = false

    /// Screenshots only (`-menuPreview YES`): the page as when signed in, on the demo; nothing can reach a server.
    private var live: Bool { store.live || Launch.menuPreview }
    private var usernameChanged: Bool { !username.isEmpty && username != account.username }

    var body: some View {
        Form {
            Group {
                if !live {
                    Section {
                        Text(Guest.on ? "Je gebruikt de app als gast. Log in om je profiel, wachtwoord en tweestapsverificatie te beheren." : "Je bekijkt de voorbeelden. Log in om je profiel, wachtwoord en tweestapsverificatie te beheren.")
                            .font(.inter(15, 450)).foregroundStyle(Brand.inkSoft)
                        ActionButton(title: "Inloggen of account maken", action: onSignIn).padding(.vertical, 6)
                    }
                } else {
                    photoSection
                    profileSection
                    passwordSection
                    twoFactorSection
                    // Two real buttons straight on the page, as on Android (Mark): signing out is ordinary, so it has the
                    // quiet look; only deleting is red. Deleting sits at the very bottom (Apple wants it in the app).
                    Section {
                        VStack(spacing: 10) {
                            ActionButton(title: "Uitloggen", systemImage: "rectangle.portrait.and.arrow.right", kind: .second) { confirmSignOut = true }
                            ActionButton(title: "Account helemaal verwijderen", systemImage: "trash", kind: .danger, busy: deleting) {
                                guard !deleting else { return }
                                deletePassword = ""; deleteNote = nil; confirmDelete = true
                            }
                        }
                        .listRowBackground(Color.clear)
                        .listRowInsets(EdgeInsets())
                    } footer: {
                        // A refused deletion says why in the line that is already there, so it is always in view.
                        if let deleteNote { Text(deleteNote).foregroundStyle(Brand.danger) } else { Text("Ingelogd op \(Api.shared.host).") }
                    }
                }
            }
            .listRowBackground(Brand.raised)
        }
        .formStyle(.grouped)
        // Scrolling takes the keyboard down, as on the sign-in page.
        .scrollDismissesKeyboard(.interactively)
        .scrollContentBackground(.hidden)
        .background(Brand.paper)
        .navigationTitle("Account")
        .navigationBarTitleDisplayMode(.large)
        // A saved or failed note under a section slides in and out instead of popping.
        .animation(.calm, value: profileNote?.0)
        .animation(.calm, value: passwordNote?.0)
        // Questions are alerts in the middle of the screen, everywhere in the app: a confirmationDialog is a balloon
        // hanging off the button these days, without Annuleren (Mark).
        .alert("Uitloggen van \(Api.shared.host)?", isPresented: $confirmSignOut) {
            Button("Annuleren", role: .cancel) {}
            Button("Uitloggen", role: .destructive, action: onSignIn)
        } message: { Text("Je reizen blijven op de server. Daarna kom je op het inlogscherm.") }
        // The password once more, so a phone left unlocked cannot do it.
        .alert("Account verwijderen?", isPresented: $confirmDelete) {
            SecureField("Je wachtwoord", text: $deletePassword)
            Button("Annuleren", role: .cancel) { deletePassword = "" }
            Button("Verwijderen", role: .destructive) { deleteAccount() }
                .disabled(deletePassword.isEmpty)
        } message: {
            Text("Dit kan niet ongedaan worden. Je account, je eigen reizen, routes en reacties verdwijnen van de server. Reizen met anderen erop blijven voor hen bestaan. Je foto's in Immich blijven staan.")
        }
        .sheet(item: $twoFactorFlow) { flow in
            TwoFactorSheet(flow: flow) { Task { twoFactor = try? await SettingsRemote.twoFactor() } }
        }
        // Again once your own trips are in: opened right after signing in, the page stood there without a name.
        .task(id: live) {
            if Launch.menuPreview && !store.live { name = "Mark"; username = "mark"; account.displayName = "Mark"; account.username = "mark"; account.email = "mark@voorbeeld.nl"; twoFactor = .init(enabled: false, codesLeft: 0); return }
            guard live, !loaded else { return }
            if let me = store.me { account.id = me.id; account.displayName = me.name; account.username = me.username; account.hasAvatar = me.hasAvatar }
            name = account.displayName
            username = account.username
            if let a = try? await SettingsRemote.account() {
                account = a
                name = a.displayName
                username = a.username
            }
            twoFactor = try? await SettingsRemote.twoFactor()
            loaded = true
        }
        .task(id: username) {
            // Whether the new name is free, a moment after the last key.
            free = nil
            guard usernameChanged, username.count >= 3 else { return }
            checking = true
            try? await Task.sleep(for: .milliseconds(400))
            guard !Task.isCancelled else { return }
            free = await SettingsRemote.usernameFree(username)
            checking = false
        }
        .onChange(of: photo) { _, item in if let item { pick(item) } }
    }

    // MARK: Photo

    /// As on Android: the face with a small camera on it, your name and username beside it. A tap on the face picks
    /// a photo; with one there, a menu offers looking at it, another one, cutting it again or taking it away.
    private var photoSection: some View {
        Section {
            HStack(spacing: 16) {
                photoButton
                VStack(alignment: .leading, spacing: 2) {
                    Text(account.displayName.isEmpty ? name : account.displayName)
                        .font(.outfit(20, 650)).foregroundStyle(Brand.ink).lineLimit(2).minimumScaleFactor(0.85)
                    Text("@\(account.username)").font(.inter(15)).foregroundStyle(Brand.inkSoft).lineLimit(1)
                }
                Spacer(minLength: 0)
            }
            .padding(.vertical, 6)
            .photosPicker(isPresented: $choosingPhoto, selection: $photo, matching: .images)
            .alert("Profielfoto verwijderen?", isPresented: $confirmRemovePhoto) {
                Button("Annuleren", role: .cancel) {}
                Button("Verwijderen", role: .destructive) { removePhoto() }
            } message: { Text("Je initiaal komt er weer voor in de plaats.") }
        } header: { Text("Profielfoto") } footer: {
            // What came of it stands in the place of the line that is already there, so nothing below it moves.
            ZStack(alignment: .topLeading) {
                Text("Zo zien reisgenoten je op kaarten en in tijdlijnen. Tik op je foto om hem te wijzigen.")
                    .opacity(photoNote == nil ? 1 : 0)
                    .accessibilityHidden(photoNote != nil)
                if let photoNote { Text(photoNote.0).foregroundStyle(photoNote.1 ? Brand.danger : Brand.inkSoft) }
            }
        }
    }

    private var myId: String? { account.id.isEmpty ? store.me?.id : account.id }

    private var face: some View {
        Avatar(userId: myId, hasAvatar: account.hasAvatar, initial: String((name.isEmpty ? "?" : name).prefix(1)).uppercased(),
               color: Brand.accent.opacity(0.14), ink: Brand.accent, size: 76)
            .onGeometryChange(for: CGRect.self) { $0.frame(in: .global) } action: { faceFrame.rect = $0 }
            .overlay(alignment: .bottomTrailing) { CameraBadge(busy: photoBusy) }
    }

    @ViewBuilder private var photoButton: some View {
        if account.hasAvatar {
            Menu {
                Section {
                    Button("Foto bekijken", systemImage: "photo") {
                        withPhoto { image in
                            // The menu folds back into the face first; its words ran through the photo growing out of it.
                            Task {
                                try? await Task.sleep(for: .milliseconds(200))
                                Panels.shared.peek = PeekPhoto(image: image, from: faceFrame.rect)
                            }
                        }
                    }
                    Button("Andere foto kiezen", systemImage: "camera") { choosingPhoto = true }
                    Button("Foto bijsnijden", systemImage: "crop") { withPhoto(crop) }
                }
                Section {
                    Button("Foto verwijderen", systemImage: "trash", role: .destructive) { confirmRemovePhoto = true }
                }
            } label: { face }
            .disabled(photoBusy)
            .accessibilityLabel("Profielfoto wijzigen")
        } else {
            Button { choosingPhoto = true } label: { face }
                .buttonStyle(PressStyle(scale: 0.96))
                .disabled(photoBusy)
                .accessibilityLabel("Foto kiezen")
        }
    }

    /// The photo as it is now, from memory or else from the server.
    private func withPhoto(_ use: @escaping (UIImage) -> Void) {
        guard let myId else { return }
        Task {
            var image = ImageLoader.shared.cached("avatar", myId)
            if image == nil { image = await ImageLoader.shared.avatar(myId) }
            if let image { use(image) } else { photoNote = ("Deze foto kon niet gelezen worden", true) }
        }
    }

    private func pick(_ item: PhotosPickerItem) {
        photoBusy = true
        photoNote = nil
        Task {
            var image: UIImage?
            if let data = try? await item.loadTransferable(type: Data.self) { image = await PickedPhoto.read(data) }
            photoBusy = false
            photo = nil
            if let image { crop(image) } else { photoNote = ("Deze foto kon niet gelezen worden", true) }
        }
    }

    /// A new photo, or the one there is, is first put in the circle.
    private func crop(_ image: UIImage) {
        // Without the keyboard: the panel needs the room.
        UIApplication.shared.sendAction(#selector(UIResponder.resignFirstResponder), to: nil, from: nil, for: nil)
        Panels.shared.crop = CropAsk(image: image, onDone: upload)
    }

    private func upload(_ jpeg: Data) {
        photoBusy = true
        photoNote = nil
        Task {
            do {
                try await SettingsRemote.uploadAvatar(jpeg)
                account.hasAvatar = true
                if let myId { await ImageLoader.shared.replaceAvatar(myId, with: jpeg) }
                Haptic.tap()
                photoNote = ("Profielfoto opgeslagen.", false)
                await store.load()
            } catch {
                photoNote = ((error as? Api.Failure)?.message ?? "Uploaden lukte niet", true)
            }
            photoBusy = false
        }
    }

    private func removePhoto() {
        photoBusy = true
        photoNote = nil
        Task {
            do {
                try await SettingsRemote.removeAvatar()
                account.hasAvatar = false
                if let myId { ImageLoader.shared.forget("avatar/\(myId)") }
                photoNote = ("Profielfoto verwijderd.", false)
                await store.load()
            } catch {
                photoNote = ((error as? Api.Failure)?.message ?? "Verwijderen lukte niet", true)
            }
            photoBusy = false
        }
    }

    // MARK: Name and username

    private var canSaveProfile: Bool {
        !(savingProfile || name.trimmingCharacters(in: .whitespaces).isEmpty
          || (name == account.displayName && !usernameChanged) || (usernameChanged && free == false))
    }

    private var usernameBinding: Binding<String> {
        Binding(get: { username }, set: { username = $0.lowercased().filter { !$0.isWhitespace } })
    }

    @ViewBuilder private var usernameState: some View {
        if usernameChanged {
            Group {
                if checking { ProgressView().controlSize(.small) }
                else if free == true { HStack(spacing: 4) { Image(systemName: "checkmark.circle.fill"); Text("Vrij") }.foregroundStyle(.green) }
                else if free == false { HStack(spacing: 4) { Image(systemName: "xmark.circle.fill"); Text("Bezet") }.foregroundStyle(Brand.danger) }
            }
            .font(.inter(13, 600)).fixedSize()
            .padding(.leading, 6)
            .transition(.opacity)
        }
    }

    /// The main button of a card, as Inloggen on the sign-in page: the accent, full width, a capsule.
    private func mainButton(_ title: String, busy: Bool, enabled: Bool, action: @escaping () -> Void) -> some View {
        Button(action: action) {
            ZStack {
                Text(title).font(.outfit(17, 650)).opacity(busy ? 0 : 1)
                ProgressView().controlSize(.small).tint(.white).opacity(busy ? 1 : 0)
            }
            .frame(maxWidth: .infinity)
            .frame(height: 22)
            .animation(.easeInOut(duration: 0.2), value: busy)
        }
        .buttonStyle(.borderedProminent)
        .buttonBorderShape(.capsule)
        .controlSize(.large)
        .disabled(!enabled)
    }

    private func field<Content: View>(_ label: String, @ViewBuilder content: () -> Content) -> some View {
        accountField(label, content: content)
    }

    /// As on the sign-in page and on Android: each field with its name above it, the main button under them.
    private var profileSection: some View {
        Section {
            VStack(alignment: .leading, spacing: 14) {
                field("Naam") { TextField("", text: $name).textContentType(.name).nameLimit($name, NameLimit.person) }
                field("Gebruikersnaam") {
                    HStack(spacing: 2) {
                        Text("@").foregroundStyle(Brand.inkSoft)
                        TextField("", text: usernameBinding).textInputAutocapitalization(.never).autocorrectionDisabled()
                            .nameLimit($username, NameLimit.username)
                        usernameState
                    }
                }
                HStack(spacing: 12) {
                    Text("E-mail").font(.outfit(14, 600)).foregroundStyle(Brand.inkSoft)
                    Spacer(minLength: 0)
                    Text(account.email.isEmpty ? " " : account.email).font(.inter(15)).foregroundStyle(Brand.inkSoft)
                        .lineLimit(1).truncationMode(.middle)
                }
                .padding(.horizontal, 6)
                mainButton("Opslaan", busy: savingProfile, enabled: canSaveProfile, action: saveProfile)
            }
            .padding(.vertical, 8)
        } header: { Text("Naam en gebruikersnaam") } footer: {
            if let profileNote { Text(profileNote.0).foregroundStyle(profileNote.1 ? Brand.danger : Brand.inkSoft) }
            else { Text("Met je gebruikersnaam vinden anderen je om je aan een reis toe te voegen.") }
        }
        .animation(.calm, value: free)
    }

    private func saveProfile() {
        savingProfile = true
        profileNote = nil
        Task {
            do {
                try await SettingsRemote.saveProfile(displayName: name, username: usernameChanged ? username : nil)
                account.displayName = name
                if usernameChanged { account.username = username }
                profileNote = ("Opgeslagen", false)
                Haptic.tap()
                await store.load()
            } catch {
                profileNote = ((error as? Api.Failure)?.message ?? "Opslaan lukte niet", true)
            }
            savingProfile = false
        }
    }

    // MARK: Password

    private var canChangePassword: Bool { !(savingPassword || current.isEmpty || new.count < 10 || new != repeatNew) }

    private func strengthBar(_ strength: Strength) -> some View {
        VStack(alignment: .leading, spacing: 6) {
            GeometryReader { geo in
                ZStack(alignment: .leading) {
                    Capsule().fill(Brand.sunken)
                    Capsule().fill(strength.color).frame(width: geo.size.width * strength.share)
                }
            }
            .frame(height: 6)
            Text(strength.label).font(.inter(13, 550)).foregroundStyle(strength.color)
        }
        .animation(.calm, value: strength.share)
        .transition(.opacity)
    }

    private var passwordFooter: some View {
        Group {
            if let passwordNote { Text(passwordNote.0).foregroundStyle(passwordNote.1 ? Brand.danger : Brand.inkSoft) }
            else if !repeatNew.isEmpty && new != repeatNew { Text("De twee nieuwe wachtwoorden zijn niet gelijk.").foregroundStyle(Brand.danger) }
            else { Text("Minstens 10 tekens. Je blijft op dit toestel ingelogd.") }
        }
    }

    private var passwordSection: some View {
        Section {
            VStack(alignment: .leading, spacing: 14) {
                field("Huidig wachtwoord") { SecureField("", text: $current).textContentType(.password) }
                field("Nieuw wachtwoord") { SecureField("", text: $new).textContentType(.newPassword) }
                if !new.isEmpty { strengthBar(Self.strength(new)).padding(.horizontal, 6) }
                field("Herhaal nieuw wachtwoord") { SecureField("", text: $repeatNew).textContentType(.newPassword) }
                mainButton("Wachtwoord wijzigen", busy: savingPassword, enabled: canChangePassword, action: changePassword)
            }
            .padding(.vertical, 8)
        } header: { Text("Wachtwoord") } footer: { passwordFooter }
        .animation(.calm, value: new.isEmpty)
    }

    struct Strength { let share: CGFloat; let label: String; let color: Color }

    static func strength(_ p: String) -> Strength {
        var score = 0
        if p.count >= 10 { score += 1 }
        if p.count >= 14 { score += 1 }
        if p.rangeOfCharacter(from: .uppercaseLetters) != nil && p.rangeOfCharacter(from: .lowercaseLetters) != nil { score += 1 }
        if p.rangeOfCharacter(from: .decimalDigits) != nil { score += 1 }
        if p.rangeOfCharacter(from: CharacterSet.alphanumerics.inverted) != nil { score += 1 }
        if p.count < 10 { return Strength(share: 0.2, label: "Te kort", color: Brand.danger) }
        switch score {
        case ...2: return Strength(share: 0.45, label: "Zwak", color: .orange)
        case 3: return Strength(share: 0.7, label: "Redelijk", color: Color(hex: 0xD9A441))
        default: return Strength(share: 1, label: "Sterk", color: .green)
        }
    }

    private func changePassword() {
        savingPassword = true
        passwordNote = nil
        Task {
            do {
                try await SettingsRemote.changePassword(current: current, new: new)
                current = ""; new = ""; repeatNew = ""
                passwordNote = ("Je wachtwoord is gewijzigd", false)
                Haptic.tap()
            } catch {
                passwordNote = ((error as? Api.Failure)?.message ?? "Wijzigen lukte niet", true)
            }
            savingPassword = false
        }
    }

    // MARK: Delete

    private func deleteAccount() {
        let password = deletePassword
        deletePassword = ""
        guard !password.isEmpty else { deleteNote = "Vul je wachtwoord in om je account te verwijderen."; return }
        deleting = true
        deleteNote = nil
        Task {
            do {
                try await SettingsRemote.deleteAccount(password: password)
                deleting = false
                // Never in test mode: that "success" is only a blocked write.
                if !Api.dryRun { onSignIn() }
            } catch {
                deleting = false
                let failure = error as? Api.Failure
                switch failure?.status {
                case 403: deleteNote = "Dat wachtwoord klopt niet."
                case 409: deleteNote = "Je bent de enige beheerder van deze server. Maak eerst iemand anders beheerder."
                default: deleteNote = failure?.message ?? "Account verwijderen lukte niet."
                }
                Haptic.tap()
            }
        }
    }

    // MARK: Two-step

    private var twoFactorSection: some View {
        Section {
            if let twoFactor {
                LabeledContent {
                    Text(twoFactor.enabled ? "Aan" : "Uit").foregroundStyle(twoFactor.enabled ? .green : Brand.inkSoft)
                } label: {
                    Label("Tweestapsverificatie", systemImage: twoFactor.enabled ? "checkmark.shield.fill" : "shield")
                }
                // The line under it from the card's edge, as the one after it.
                .alignmentGuide(.listRowSeparatorLeading) { d in d[.leading] }
                // Real buttons, not lines of coloured text (Mark): a second one, and turning off in red.
                if twoFactor.enabled {
                    LabeledContent("Herstelcodes over") { Text("\(twoFactor.codesLeft)").foregroundStyle(Brand.inkSoft) }
                    VStack(spacing: 10) {
                        ActionButton(title: "Nieuwe herstelcodes", kind: .second) { twoFactorFlow = .newCodes }
                        ActionButton(title: "Uitzetten", kind: .danger) { twoFactorFlow = .disable }
                    }
                    .padding(.vertical, 8)
                } else {
                    ActionButton(title: "Aanzetten") { twoFactorFlow = .enable }
                        .padding(.vertical, 8)
                }
            } else {
                HStack { Text("Tweestapsverificatie"); Spacer(); ProgressView().controlSize(.small) }
            }
        } header: { Text("Tweestapsverificatie") } footer: {
            Text("Inloggen vraagt naast je wachtwoord ook een code uit je authenticator-app. Telefoon kwijt? Dan werkt een herstelcode.")
        }
    }
}

/// A field as on the sign-in page: its name above it, the field in a sunken box.
private func accountField<Content: View>(_ label: String, height: CGFloat = 50, @ViewBuilder content: () -> Content) -> some View {
    VStack(alignment: .leading, spacing: 6) {
        Text(label).font(.outfit(14, 600)).foregroundStyle(Brand.inkSoft).padding(.leading, 6)
        content()
            .font(.inter(17))
            .padding(.leading, 16)
            .padding(.trailing, 12)
            .frame(height: height)
            .background(Brand.sunken, in: .rect(cornerRadius: 16))
            .nameLimitNote()
    }
}

/// Where the face is on the screen. Not a state: it changes with every step of scrolling, and nothing is drawn from it.
private final class FaceFrame { var rect = CGRect.zero }

enum TwoFactorFlow: String, Identifiable {
    case enable, disable, newCodes
    var id: String { rawValue }
}

/// Turning two-step on (password, QR and key, a code, then the recovery codes), off, or getting new codes.
private struct TwoFactorSheet: View {
    let flow: TwoFactorFlow
    let onDone: () -> Void
    @Environment(\.dismiss) private var dismiss
    @State private var password = ""
    @State private var code = ""
    @State private var setup: (secret: String, uri: String)?
    @State private var codes: [String]?
    @State private var busy = false
    @State private var error: String?
    @State private var copied = false
    /// No phone at hand: one of the recovery codes instead of the app's code, as when signing in.
    @State private var recovery = false

    var body: some View {
        NavigationStack {
            Form {
                Group {
                    if let codes {
                        Section {
                            if codes.isEmpty {
                                Text("Klaar.").font(.inter(15, 500))
                            } else {
                                LazyVGrid(columns: [GridItem(.flexible(), spacing: 8), GridItem(.flexible())], spacing: 8) {
                                    // Each code on one line in its own tile, as on Android; they wrapped crooked before.
                                    ForEach(codes, id: \.self) { c in
                                        Text(c)
                                            .font(.system(size: 15, weight: .medium, design: .monospaced))
                                            .lineLimit(1)
                                            .minimumScaleFactor(0.7)
                                            .frame(maxWidth: .infinity)
                                            .padding(.vertical, 10)
                                            .padding(.horizontal, 8)
                                            .background(Brand.sunken, in: .rect(cornerRadius: 12))
                                    }
                                }
                                .padding(.vertical, 6)
                                ActionButton(title: copied ? "Gekopieerd" : "Kopieer alle codes", systemImage: copied ? "checkmark" : "doc.on.doc", kind: .second) {
                                    Api.copySecret(codes.joined(separator: "\n"))
                                    copied = true
                                    Haptic.tap()
                                }
                                .padding(.vertical, 8)
                            }
                        } header: { Text(codes.isEmpty ? "Tweestapsverificatie" : "Herstelcodes") } footer: {
                            // Turned off there are no codes: it said how to keep codes that were not there.
                            Text(codes.isEmpty ? "Staat uit. Je logt weer in met alleen je wachtwoord." : "Je ziet ze maar één keer. Elke code werkt één keer, voor als je telefoon kwijt is. Bewaar ze bijvoorbeeld in je wachtwoordmanager.")
                        }
                    } else if flow == .enable, let setup {
                        Section {
                            HStack { Spacer(); QRCode(text: setup.uri).frame(width: 200, height: 200); Spacer() }.padding(.vertical, 8)
                            HStack {
                                Text(setup.secret).font(.system(size: 14, weight: .medium, design: .monospaced)).lineLimit(2).textSelection(.enabled)
                                Spacer()
                                SmallActionButton(title: copied ? "Gekopieerd" : "Kopieer", longest: "Gekopieerd") {
                                    Api.copySecret(setup.secret)
                                    copied = true
                                    Haptic.tap()
                                }
                            }
                        } header: { Text("Scan met je authenticator-app") } footer: { Text("Of vul de sleutel met de hand in.") }
                        Section {
                            VStack(alignment: .leading, spacing: 14) {
                                VStack(alignment: .leading, spacing: 6) {
                                    Text("Code uit de app").font(.outfit(14, 600)).foregroundStyle(Brand.inkSoft).padding(.leading, 6)
                                    CodeBoxes(code: $code, autoFocus: false)
                                }
                                ActionButton(title: "Aanzetten", busy: busy, enabled: code.filter(\.isNumber).count >= 6 && !busy) {
                                    run { codes = try await SettingsRemote.twoFactorEnable(code: code) }
                                }
                            }
                            .padding(.vertical, 8)
                        } footer: { if let error { Text(error).foregroundStyle(Brand.danger) } }
                    } else {
                        Section {
                            // Fields with their name above them and real buttons under them, as on the account page and
                            // the sign-in page (Mark): no lines of coloured text.
                            VStack(alignment: .leading, spacing: 14) {
                                accountField("Wachtwoord") { SecureField("", text: $password).textContentType(.password) }
                                if flow != .enable {
                                    // The app's code in six boxes, as when signing in; a recovery code as typed.
                                    if recovery {
                                        accountField("Herstelcode", height: 56) {
                                            TextField("XXXX-XXXX-XXXX-XXXX", text: $code).textInputAutocapitalization(.characters).autocorrectionDisabled()
                                        }
                                        .transition(.identity)
                                    } else {
                                        VStack(alignment: .leading, spacing: 6) {
                                            Text("Code uit de app").font(.outfit(14, 600)).foregroundStyle(Brand.inkSoft).padding(.leading, 6)
                                            CodeBoxes(code: $code, autoFocus: false)
                                        }
                                        .transition(.identity)
                                    }
                                    // Under the field it changes, as when signing in.
                                    CodeKindLink(recovery: recovery) { recovery.toggle(); code = "" }
                                        .padding(.leading, 6)
                                        .padding(.vertical, -8)
                                }
                                ActionButton(
                                    title: flow == .enable ? "Verder" : flow == .disable ? "Uitzetten" : "Nieuwe codes maken",
                                    kind: flow == .disable ? .dangerMain : .main, busy: busy,
                                    enabled: !password.isEmpty && (flow == .enable || code.trimmingCharacters(in: .whitespaces).count >= 6) && !busy
                                ) { go() }
                            }
                            .padding(.vertical, 8)
                        } header: { Text(flow == .enable ? "Bevestig met je wachtwoord" : "Bevestig dat jij het bent") } footer: {
                            if let error { Text(error).foregroundStyle(Brand.danger) }
                            else if flow == .disable { Text("Daarna log je weer in met alleen je wachtwoord.") }
                            else if flow == .newCodes { Text("Je oude herstelcodes werken daarna niet meer.") }
                        }
                    }
                }
                .listRowBackground(Brand.raised)
            }
            .scrollDismissesKeyboard(.interactively)
            .scrollContentBackground(.hidden)
            .background(Brand.paper)
            .navigationTitle(flow == .enable ? "Tweestaps aanzetten" : flow == .disable ? "Tweestaps uitzetten" : "Nieuwe herstelcodes")
            .animation(.calm, value: error)
            .navigationBarTitleDisplayMode(.inline)
            .toolbar {
                ToolbarItem(placement: .topBarTrailing) {
                    if codes != nil { Button("Klaar") { dismiss() } } else { Button(role: .close) { dismiss() }.tint(.primary) }
                }
            }
            .animation(.calm, value: codes)
        }
        .onDisappear { password = ""; code = ""; onDone() }
    }

    private func go() {
        switch flow {
        case .enable:
            run {
                guard let s = try await SettingsRemote.twoFactorSetup(password: password) else { throw Api.Failure(message: "De server stuurde geen sleutel terug") }
                setup = s
                password = ""
            }
        case .disable:
            run {
                try await SettingsRemote.twoFactorDisable(password: password, code: code)
                codes = []
            }
        case .newCodes:
            run { codes = try await SettingsRemote.twoFactorNewCodes(password: password, code: code) }
        }
    }

    private func run(_ work: @escaping () async throws -> Void) {
        busy = true
        error = nil
        Task {
            do { try await work(); Haptic.tap() } catch { self.error = (error as? Api.Failure)?.message ?? "Dat lukte niet" }
            busy = false
            // Copying the key above said Gekopieerd on the button of the recovery codes too, before they were copied.
            if codes != nil { copied = false }
        }
    }
}

/// A QR code, drawn crisp at any size.
struct QRCode: View {
    let text: String

    var body: some View {
        if let image = Self.make(text) {
            Image(uiImage: image).interpolation(.none).resizable().scaledToFit()
                .padding(10)
                .background(.white, in: .rect(cornerRadius: 14))
                .accessibilityLabel("QR-code voor je authenticator-app")
        }
    }

    static func make(_ text: String) -> UIImage? {
        let filter = CIFilter.qrCodeGenerator()
        filter.message = Data(text.utf8)
        filter.correctionLevel = "M"
        guard let out = filter.outputImage, let cg = CIContext().createCGImage(out, from: out.extent) else { return nil }
        return UIImage(cgImage: cg)
    }
}
