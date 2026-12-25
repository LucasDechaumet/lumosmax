import SwiftUI

private let all = "__all__", favorites = "__fav__"

struct LiveScreen: View {
    @Environment(Repository.self) private var repo
    @Environment(Navigator.self) private var nav
    @State private var category = all
    @State private var shown: [Channel] = []
    @State private var recents: [Channel] = []

    private struct Need: Equatable { let stamp: UUID, category: String, favorites: Set<String>, recent: [String] }

    var body: some View {
        let lib = repo.library, marks = repo.prefs.marks
        let categories = [Category(id: all, name: "Toutes les chaînes"), Category(id: favorites, name: "Favoris")] + lib.liveCategories
        let recentIds = category == all ? marks.recentIds("ch:", 15) : []
        if lib.channels.isEmpty { CenterMessage(title: "Aucune chaîne", subtitle: "La source ne contient pas de chaînes en direct.") } else {
            VStack(spacing: 0) {
                PageHeader(title: categories.first { $0.id == category }?.name ?? "TV", detail: "\(formatCount(shown.count)) chaîne\(shown.count > 1 ? "s" : "")")
                CategoryBar(categories: categories, selected: $category, icons: [favorites: "heart.fill"])
                ScrollView {
                    VStack(alignment: .leading, spacing: 12) {
                        if !recents.isEmpty {
                            SectionTitle("Vues récemment").padding(.horizontal, Lumos.edge)
                            ScrollView(.horizontal, showsIndicators: false) {
                                LazyHStack(spacing: 12) { ForEach(recents) { tile($0, marks).frame(width: 118) } }.padding(.horizontal, Lumos.edge)
                            }
                            .frame(height: 94)
                            SectionTitle("Toutes les chaînes").padding(.horizontal, Lumos.edge).padding(.top, 8)
                        }
                        if shown.isEmpty {
                            Text(category == favorites ? "Aucun favori pour l'instant. Restez appuyé sur une chaîne pour l'ajouter ici." : "Cette catégorie est vide.")
                                .foregroundStyle(Lumos.secondary).padding(Lumos.edge)
                        }
                        LazyVGrid(columns: [GridItem(.adaptive(minimum: 106, maximum: 170), spacing: 12)], spacing: 12) { ForEach(shown) { tile($0, marks) } }.padding(.horizontal, Lumos.edge)
                    }
                    .padding(.top, 28).padding(.bottom, tabBarSpace)
                }
                .scrollFade().id(category) // une nouvelle catégorie repart du haut
            }
            .task(id: Need(stamp: lib.stamp, category: category, favorites: category == favorites ? marks.favorites : [], recent: recentIds)) {
                let c = category, favs = marks.favorites
                (shown, recents) = await Task.detached {
                    let list = c == all ? lib.channels : c == favorites ? lib.channels.filter { favs.contains($0.key) } : lib.channels.filter { $0.categoryId == c }
                    return (list, pick(recentIds, from: lib.channels))
                }.value
            }
        }
    }

    private func tile(_ ch: Channel, _ marks: Marks) -> some View {
        ChannelTile(channel: ch, favorite: marks.isFavorite(ch.key)) { open(ch) }
    }

    private func open(_ ch: Channel) {
        let list = shown.contains(ch) ? shown : repo.library.channels
        nav.play(list.map(\.playable), list.firstIndex(of: ch) ?? 0)
    }
}

/// Retrouve des contenus dans l'ordre des identifiants donnés.
func pick<T: Identifiable>(_ ids: [String], from items: [T]) -> [T] where T.ID == String {
    if ids.isEmpty { return [] }
    let wanted = Set(ids)
    var found: [String: T] = [:]
    for i in items where wanted.contains(i.id) && found[i.id] == nil { found[i.id] = i; if found.count == wanted.count { break } }
    return ids.compactMap { found[$0] }
}
