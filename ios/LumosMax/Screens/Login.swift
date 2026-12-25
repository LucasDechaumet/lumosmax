import SwiftUI

struct LoginScreen: View {
    @Environment(Repository.self) private var repo
    @Environment(Navigator.self) private var nav
    @State private var m3uMode = false
    @State private var name = ""
    @State private var server = "http://"
    @State private var user = ""
    @State private var pass = ""
    @State private var playlist = "http://"
    @State private var guide = ""

    private var step: String? { if case let .loading(s) = repo.state { s } else { nil } }

    var body: some View {
        GeometryReader { g in ScrollView {
            VStack(alignment: .leading, spacing: 0) {
                Logo(size: 60).frame(maxWidth: .infinity)
                VStack(alignment: .leading, spacing: 14) {
                    HStack(spacing: 8) {
                        Pill("Xtream Codes", selected: !m3uMode) { m3uMode = false }
                        Pill("Playlist M3U", selected: m3uMode) { m3uMode = true }
                    }
                    Field(label: "Nom du profil", text: $name)
                    if m3uMode {
                        Field(label: "URL de la playlist", text: $playlist, web: true)
                        Field(label: "URL du guide TV (EPG, facultatif)", text: $guide, web: true)
                    } else {
                        Field(label: "Adresse du serveur", text: $server, web: true)
                        Field(label: "Nom d'utilisateur", text: $user, web: true)
                        Field(label: "Mot de passe", text: $pass, secret: true)
                    }
                    if case let .error(message) = repo.state { Text(message).font(.bodyMedium).foregroundStyle(Lumos.live) }
                    Pill(step ?? "Se connecter", prominent: true, wide: true, action: submit).padding(.top, 4)
                }
                .padding(20).glassPanel(28).padding(.top, 30)
            }
            .padding(.horizontal, Lumos.edge).padding(.vertical, 24).frame(maxWidth: 560).frame(maxWidth: .infinity, minHeight: g.size.height)
        }
        .scrollDismissesKeyboard(.interactively).scrollIndicators(.hidden) }
        .background { Ambient() }
        .foregroundStyle(.white)
        .onAppear { repo.clearError() }
    }

    private func submit() {
        if step != nil { return }
        func t(_ s: String) -> String { s.trimmingCharacters(in: .whitespacesAndNewlines) }
        let source: Source = m3uMode ? .m3u(url: t(playlist), epg: t(guide).isEmpty ? nil : t(guide)) : .xtream(server: t(server), username: t(user), password: t(pass))
        Task { if await repo.add(String(name.prefix(18)), source) { nav.addingAccount = false; nav.go(.home) } }
    }
}
