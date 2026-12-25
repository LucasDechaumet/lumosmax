import SwiftUI

private let palettes: [(UInt32, UInt32)] = [(0xFFC766, 0xE0683C), (0x7AA8FF, 0x3D4FD1), (0x6FE0C0, 0x1C8C8A), (0xFF8FB1, 0xB9317C), (0xC59BFF, 0x6A3BC4), (0xB8E06A, 0x4C8F2F)]

struct Avatar: View {
    let name: String, color: Int
    var size: CGFloat = 104
    var body: some View {
        let p = palettes[abs(color) % palettes.count]
        Circle().fill(LinearGradient(colors: [Color(hex: p.0), Color(hex: p.1)], startPoint: .topLeading, endPoint: .bottomTrailing)).frame(width: size, height: size)
            .overlay { Text(name.trimmingCharacters(in: .whitespaces).prefix(1).uppercased()).font(Outfit.font(size * 0.44, .light)).foregroundStyle(.white) }.accessibilityHidden(true)
    }
}

/// « Qui regarde ? » : affiché à chaque démarrage. On y change, ajoute, modifie ou supprime un profil.
struct ProfileScreen: View {
    @Environment(Repository.self) private var repo
    @Environment(Navigator.self) private var nav
    @State private var managing = false
    @State private var locked: Profile?
    @State private var editing: Profile?

    var body: some View {
        let profiles = repo.prefs.profiles
        GeometryReader { g in
            ScrollView {
                VStack(spacing: 40) {
                    Text(managing ? "Gérer les profils" : "Qui regarde ?").font(.displayLarge)
                    LazyVGrid(columns: Array(repeating: GridItem(.flexible(), spacing: 20), count: g.size.width > 600 ? 4 : 2), spacing: 30) {
                        ForEach(profiles) { p in
                            bubble(p.name, locked: p.pin != nil) { if p.pin == nil { open(p) } else { locked = p } } content: {
                                Avatar(name: p.name, color: p.color, size: 112).overlay { if managing { Circle().fill(.black.opacity(0.75)); Image(systemName: "pencil").font(.system(size: 28)) } }
                            }
                        }
                        bubble("Ajouter", locked: false) { nav.addingAccount = true } content: {
                            Circle().fill(Lumos.glass).overlay(Circle().strokeBorder(Lumos.border, lineWidth: 1)).frame(width: 112, height: 112).overlay { Image(systemName: "plus").font(.system(size: 34, weight: .light)) }
                        }
                    }
                    .frame(maxWidth: 640)
                    Pill(managing ? "Terminé" : "Gérer les profils", icon: managing ? "checkmark" : "pencil", selected: managing) { managing.toggle() }
                }
                .padding(Lumos.edge).frame(maxWidth: .infinity, minHeight: g.size.height)
            }
            .scrollBounceBehavior(.basedOnSize)
        }
        .background { Ambient() }
        .onAppear { if let p = repo.prefs.active { repo.preload(p) } }
        .sheet(item: $locked) { p in PinSheet(title: "Code de \(p.name)") { code in if code == p.pin { locked = nil; open(p); return true }; return false } }
        .sheet(item: $editing) { p in
            ProfileEditor(profile: p) {
                if p.id == repo.prefs.activeId { repo.reset() }
                repo.prefs.remove(p.id)
                if repo.prefs.profiles.isEmpty { nav.go(.login) } else { managing = false }
            }
        }
    }

    private func open(_ p: Profile) { if managing { editing = p } else { nav.go(.loading(p, refresh: false)) } }

    private func bubble(_ name: String, locked: Bool, action: @escaping () -> Void, @ViewBuilder content: () -> some View) -> some View {
        Button(action: action) {
            VStack(spacing: 14) {
                content()
                HStack(spacing: 5) {
                    if locked { Image(systemName: "lock.fill").font(.system(size: 11)).foregroundStyle(Lumos.tertiary).accessibilityLabel("Protégé par un code") }
                    Text(name).font(.titleMedium).foregroundStyle(Lumos.secondary).lineLimit(1)
                }
            }
        }
        .buttonStyle(BubbleStyle())
    }
}

private struct BubbleStyle: ButtonStyle {
    func makeBody(configuration c: Configuration) -> some View { c.label.scaleEffect(c.isPressed ? 0.93 : 1).animation(.easeOut(duration: 0.15), value: c.isPressed) }
}

/// Pavé à quatre chiffres. `onCode` renvoie faux si le code est refusé.
struct PinSheet: View {
    let title: String
    let onCode: (String) -> Bool
    @State private var code = ""
    @State private var wrong = 0

    var body: some View {
        VStack(spacing: 18) {
            Text(title).font(.headlineMedium)
            HStack(spacing: 16) { ForEach(0..<4, id: \.self) { i in Circle().fill(i < code.count ? .white : .clear).overlay(Circle().strokeBorder(Lumos.secondary, lineWidth: 1)).frame(width: 14, height: 14) } }
                .modifier(Shake(turns: CGFloat(wrong))).accessibilityLabel("\(code.count) chiffres sur 4")
            Text(wrong > 0 && code.isEmpty ? "Code incorrect" : " ").font(.bodySmall).foregroundStyle(Lumos.live)
            VStack(spacing: 14) {
                ForEach([["1", "2", "3"], ["4", "5", "6"], ["7", "8", "9"], ["", "0", "<"]], id: \.self) { row in
                    HStack(spacing: 22) {
                        ForEach(row, id: \.self) { k in
                            if k.isEmpty { Color.clear.frame(width: 72, height: 72) } else {
                                Button { press(k) } label: { Group { if k == "<" { Image(systemName: "delete.left").font(.system(size: 20)) } else { Text(k).font(.displaySmall) } }.frame(width: 72, height: 72) }
                                    .buttonStyle(TileStyle(radius: 36, fill: Lumos.glass)).accessibilityLabel(k == "<" ? "Effacer" : k)
                            }
                        }
                    }
                }
            }
        }
        .padding(.top, 34).frame(maxHeight: .infinity, alignment: .top).foregroundStyle(.white)
        .sensoryFeedback(.error, trigger: wrong)
        .lumosSheet([.height(530)])
    }

    private func press(_ k: String) {
        if k == "<" { code = String(code.dropLast()); return }
        guard code.count < 4 else { return }
        code += k
        if code.count == 4 { Task { try? await Task.sleep(for: .milliseconds(150)); if !onCode(code) { withAnimation(.linear(duration: 0.35)) { wrong += 1 } }; code = "" } }
    }
}

private struct Shake: GeometryEffect {
    var turns: CGFloat
    var animatableData: CGFloat { get { turns } set { turns = newValue } }
    func effectValue(size: CGSize) -> ProjectionTransform { ProjectionTransform(CGAffineTransform(translationX: 9 * sin(turns * .pi * 6), y: 0)) }
}

/// Nom, couleur et code du profil.
struct ProfileEditor: View {
    let profile: Profile
    var onDelete: (() -> Void)?
    @Environment(Repository.self) private var repo
    @Environment(\.dismiss) private var dismiss
    @State private var name = ""
    @State private var color = 0
    @State private var pin: String?
    @State private var asking = false
    @State private var confirming = false

    var body: some View {
        VStack(alignment: .leading, spacing: 22) {
            HStack(alignment: .bottom, spacing: 18) { Avatar(name: name, color: color, size: 66); Field(label: "Nom du profil", text: $name) }
            HStack {
                ForEach(0..<Prefs.colors, id: \.self) { c in
                    Button { color = c } label: { Avatar(name: c == color ? "✓" : " ", color: c, size: 44).frame(maxWidth: .infinity) }.buttonStyle(BubbleStyle()).accessibilityLabel("Couleur \(c + 1)").accessibilityAddTraits(c == color ? .isSelected : [])
                }
            }
            VStack(spacing: 10) {
                Pill(pin == nil ? "Protéger par un code" : "Retirer le code", icon: pin == nil ? "lock" : "lock.open", wide: true) { if pin == nil { asking = true } else { pin = nil } }
                if onDelete != nil { Pill("Supprimer ce profil", icon: "trash", wide: true) { confirming = true } }
                Pill("Enregistrer", prominent: true, wide: true) {
                    let n = name.trimmingCharacters(in: .whitespaces)
                    repo.prefs.update(Profile(id: profile.id, name: n.isEmpty ? profile.name : String(n.prefix(18)), color: color, pin: pin)); dismiss()
                }
            }
        }
        .padding(24).padding(.top, 14).frame(maxHeight: .infinity, alignment: .top).foregroundStyle(.white)
        .lumosSheet([.height(onDelete == nil ? 330 : 385), .large])
        .onAppear { name = profile.name; color = profile.color; pin = profile.pin }
        .sheet(isPresented: $asking) { PinSheet(title: "Choisissez un code") { pin = $0; asking = false; return true } }
        .sheet(isPresented: $confirming) {
            ChoiceSheet(title: "Supprimer \(profile.name) ?", options: [("no", "Annuler"), ("yes", "Supprimer")], details: ["yes": "Efface aussi ses favoris et son historique"], danger: ["yes"]) { if $0 == "yes" { dismiss(); onDelete?() } }
        }
    }
}
