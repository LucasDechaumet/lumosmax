import SwiftUI

/// Un réglage : ce qu'il propose, ce que chaque choix change, et où il est rangé.
private struct Setting: Identifiable {
    let title: String, options: [(id: String, name: String)]
    var details: [String: String] = [:]
    let get: @MainActor (Prefs) -> String, set: @MainActor (Prefs, String) -> Void
    var id: String { title }
}

private let yesNo: [(id: String, name: String)] = [("true", "Activé"), ("false", "Désactivé")]
private let languages: [(id: String, name: String)] = Languages.targets.map { ($0.0, $0.1) }

@MainActor private let sections: [(name: String, icon: String, items: [Setting])] = [
    ("Lecture", "play.circle", [
        Setting(title: "Épisode suivant", options: [("true", "Lancer automatiquement"), ("false", "Revenir à la série")], get: { "\($0.autoNext)" }, set: { $0.autoNext = $1 == "true" }),
        Setting(title: "Saut avant et arrière", options: [("10", "10 secondes"), ("30", "30 secondes")], get: { "\($0.skipSeconds)" }, set: { $0.skipSeconds = Int($1) ?? 10 }),
        Setting(title: "Qualité et connexion", options: NetworkMode.allCases.map { ($0.rawValue, $0.label) }, details: Dictionary(uniqueKeysWithValues: NetworkMode.allCases.map { ($0.rawValue, $0.detail) }), get: { $0.networkMode.rawValue }, set: { $0.networkMode = NetworkMode(rawValue: $1) ?? .auto }),
        Setting(title: "Format des chaînes", options: [("ts", "MPEG-TS"), ("m3u8", "HLS")], details: ["ts": "Démarre plus vite", "m3u8": "À essayer si une chaîne ne se lance pas, puis actualisez le catalogue"], get: { $0.liveFormat }, set: { $0.liveFormat = $1 }),
    ]),
    ("Son", "waveform", [
        Setting(title: "Langue préférée", options: [("", "Celle du film")] + languages, details: ["": "La piste principale du fichier"], get: { $0.audioLanguage }, set: { $0.audioLanguage = $1 }),
    ]),
    ("Sous-titres", "captions.bubble", [
        Setting(title: "Sous-titre 1", options: [("", "Désactivé")] + languages, details: ["": "Vous pouvez toujours les choisir pendant le film"], get: { $0.subtitleLanguages.first ?? "" }, set: { $0.subtitleLanguages = [$1] + $0.subtitleLanguages.dropFirst() }),
        Setting(title: "Sous-titre 2, plus petit", options: [("", "Aucun")] + languages, details: ["": "Une seule langue à l'écran"], get: { $0.subtitleLanguages.dropFirst().first ?? "" }, set: { $0.subtitleLanguages = $0.subtitleLanguages.prefix(1) + [$1] }),
        Setting(title: "Taille", options: [("0", "Petite"), ("1", "Moyenne"), ("2", "Grande")], get: { "\($0.subtitleSize)" }, set: { $0.subtitleSize = Int($1) ?? 1 }),
        Setting(title: "Fond", options: [("true", "Bandeau sombre"), ("false", "Ombre seule")], get: { "\($0.subtitleBackground)" }, set: { $0.subtitleBackground = $1 == "true" }),
    ]),
    ("Application", "slider.horizontal.3", [
        Setting(title: "Animation de démarrage", options: yesNo, get: { "\($0.intro)" }, set: { $0.intro = $1 == "true" }),
        Setting(title: "Son de l'animation", options: yesNo, get: { "\($0.introSound)" }, set: { $0.introSound = $1 == "true" }),
    ]),
]

struct SettingsScreen: View {
    @Environment(Repository.self) private var repo
    @Environment(Navigator.self) private var nav
    @State private var open: Setting?
    @State private var editing = false
    @State private var deleting = false
    @State private var clearing = false

    var body: some View {
        let prefs = repo.prefs, profile = prefs.active
        ScrollView {
            VStack(alignment: .leading, spacing: 26) {
                HStack(spacing: 18) {
                    Avatar(name: profile?.name ?? "", color: profile?.color ?? 0, size: 66)
                    VStack(alignment: .leading, spacing: 2) {
                        Text(profile?.name ?? "—").font(.displaySmall).lineLimit(1)
                        Text(profile?.pin != nil ? "Protégé par un code" : "Sans code").font(.bodyMedium).foregroundStyle(Lumos.tertiary)
                    }
                }
                .padding(.top, 14)
                block("Profil", "person") {
                    ListRow(title: "Changer de profil", trailing: prefs.profiles.count > 1 ? "\(prefs.profiles.count) profils" : nil) { nav.go(.profiles) }
                    ListRow(title: "Modifier ce profil") { editing = true }
                    ListRow(title: "Ajouter un profil") { nav.addingAccount = true }
                    ListRow(title: "Supprimer ce profil", danger: true) { deleting = true }
                }
                block("Abonnement", "creditcard") {
                    VStack(spacing: 12) {
                        info("Source", sourceName(prefs.source))
                        if let a = repo.account {
                            info("Valable jusqu'au", a.expiry.map { $0.formatted(.dateTime.day().month(.wide).year().locale(Locale(identifier: "fr_FR"))) } ?? "Sans date de fin")
                            if let n = repo.maxStreams { info("Connexions", "\(n)") }
                        }
                        let l = repo.library
                        info("Chaînes", formatCount(l.channels.count)); info("Films et séries", "\(formatCount(l.movies.count)) · \(formatCount(l.series.count))")
                    }
                    .padding(16)
                    ListRow(title: "Actualiser le catalogue") { if let profile { nav.go(.loading(profile, refresh: true)) } }
                }
                ForEach(sections, id: \.name) { s in
                    block(s.name, s.icon) {
                        if s.name == "Sous-titres" { SubtitlePreview().padding(.bottom, 6) }
                        ForEach(s.items) { item in
                            let v = item.get(prefs)
                            ListRow(title: item.title, trailing: item.options.first { $0.id == v }?.name ?? v) { open = item }
                        }
                        if s.name == "Application" { ListRow(title: "Effacer l'historique", danger: true) { clearing = true } }
                    }
                }
                Text("Lumos Max \(Bundle.main.infoDictionary?["CFBundleShortVersionString"] as? String ?? "")").font(.bodySmall).foregroundStyle(Lumos.tertiary).frame(maxWidth: .infinity)
            }
            .padding(.horizontal, Lumos.edge).padding(.bottom, tabBarSpace + 10).frame(maxWidth: 640).frame(maxWidth: .infinity)
        }
        .topFade()
        .sheet(item: $open) { s in ChoiceSheet(title: s.title, options: s.options, selected: s.get(prefs), details: s.details) { s.set(prefs, $0) } }
        .sheet(isPresented: $editing) { if let profile { ProfileEditor(profile: profile) } }
        .sheet(isPresented: $deleting) {
            ChoiceSheet(title: "Supprimer \(profile?.name ?? "") ?", options: [("no", "Annuler"), ("yes", "Supprimer")], details: ["yes": "Efface aussi ses favoris et son historique"], danger: ["yes"]) {
                guard $0 == "yes", let profile else { return }
                prefs.remove(profile.id); repo.reset(); nav.go(prefs.profiles.isEmpty ? .login : .profiles)
            }
        }
        .sheet(isPresented: $clearing) {
            ChoiceSheet(title: "Effacer l'historique ?", options: [("no", "Annuler"), ("yes", "Effacer")], details: ["yes": "Lectures récentes, reprises et « déjà vu » de ce profil. Les favoris et la liste À voir restent."], danger: ["yes"]) { if $0 == "yes" { prefs.clearHistory() } }
        }
    }

    private func sourceName(_ s: Source?) -> String {
        switch s { case let .xtream(server, _, _): URL(string: server)?.host() ?? server; case .m3u: "Playlist M3U"; case nil: "—" }
    }

    private func block(_ name: String, _ icon: String, @ViewBuilder content: () -> some View) -> some View {
        VStack(alignment: .leading, spacing: 10) {
            HStack(spacing: 10) { Image(systemName: icon).font(.system(size: 15)).foregroundStyle(Lumos.tertiary).accessibilityHidden(true); SectionTitle(name) }.padding(.leading, 6)
            VStack(spacing: 2) { content() }.padding(8).glassPanel()
        }
    }

    private func info(_ label: String, _ value: String) -> some View {
        HStack { Text(label).foregroundStyle(Lumos.tertiary); Spacer(); Text(value).lineLimit(1) }.accessibilityElement(children: .combine)
    }
}

/// Aperçu immédiat de la taille et du fond choisis.
private struct SubtitlePreview: View {
    @Environment(Repository.self) private var repo
    var body: some View {
        ZStack(alignment: .bottom) {
            LinearGradient(colors: [Color(hex: 0x2B3358), Color(hex: 0x7A5C6E), Color(hex: 0xD9A273)], startPoint: .topLeading, endPoint: .bottomTrailing)
            SubtitleText(first: "Voici vos sous-titres", second: repo.prefs.subtitleLanguages.count > 1 ? "Here are your subtitles" : nil, size: repo.prefs.subtitleSize, background: repo.prefs.subtitleBackground).padding(.bottom, 12)
        }
        .frame(height: 118).clipShape(.rect(cornerRadius: 18))
    }
}
