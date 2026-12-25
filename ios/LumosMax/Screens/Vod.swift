import SwiftUI

private let all = "__all__", watchlist = "__watch__", recent = "__recent__"

/// Accès uniforme aux films et aux séries.
struct Title: Identifiable, Hashable {
    let id: String, name: String, poster: String?, category: String, mark: String
    let target: Target
    /// La fiche à ouvrir.
    enum Target: Hashable { case movie(Movie), series(Series) }
}

enum Kind {
    case movies, series
    var prefix: String { self == .movies ? "mv:" : "sr:" }
    var allLabel: String { self == .movies ? "Tous les films" : "Toutes les séries" }
    func categories(_ l: Library) -> [Category] { self == .movies ? l.vodCategories : l.seriesCategories }
    func titles(_ l: Library) -> [Title] {
        switch self {
        case .movies: l.movies.map { Title(id: $0.id, name: $0.name, poster: $0.poster, category: $0.categoryId, mark: "mv:\($0.id)", target: .movie($0)) }
        case .series: l.series.map { Title(id: $0.id, name: $0.name, poster: $0.poster, category: $0.categoryId, mark: "sr:\($0.id)", target: .series($0)) }
        }
    }
}

private struct Shelf: Identifiable { let id: String, name: String, items: [Title], total: Int }

/// Des rangées par catégorie ; une catégorie choisie s'ouvre en grille.
struct CatalogScreen: View {
    let kind: Kind
    @Environment(Repository.self) private var repo
    @State private var category = all
    @State private var titles: [Title]?
    @State private var shelves: [Shelf] = []
    @State private var filtered: [Title] = []

    private struct Need: Equatable { let stamp: UUID, category: String, favorites: Set<String> }

    var body: some View {
        let lib = repo.library, marks = repo.prefs.marks, categories = kind.categories(lib)
        let bar = [Category(id: all, name: kind.allLabel), Category(id: watchlist, name: "À voir")] + categories
        Group {
            if let titles {
                if titles.isEmpty { CenterMessage(title: kind == .movies ? "Aucun film" : "Aucune série") } else {
                    let count = category == all ? titles.count : filtered.count
                    VStack(spacing: 0) {
                        PageHeader(title: bar.first { $0.id == category }?.name ?? kind.allLabel, detail: "\(formatCount(count)) titre\(count > 1 ? "s" : "")")
                        CategoryBar(categories: bar, selected: $category, icons: [watchlist: "binoculars.fill"])
                        // Les rangées restent en place sous la grille : on y revient sans perdre sa position.
                        ZStack {
                            rows(titles, marks).opacity(category == all ? 1 : 0).allowsHitTesting(category == all).accessibilityHidden(category != all)
                            if category != all { grid(marks).id(category) }
                        }
                    }
                }
            } else { Spinner().frame(maxWidth: .infinity, maxHeight: .infinity) }
        }
        .task(id: lib.stamp) {
            let k = kind
            (titles, shelves) = await Task.detached {
                let t = k.titles(lib), groups = Dictionary(grouping: t, by: \.category)
                return (t, categories.compactMap { c in groups[c.id].map { Shelf(id: c.id, name: c.name, items: Array($0.prefix(24)), total: $0.count) } })
            }.value
        }
        .task(id: Need(stamp: titles == nil ? UUID() : lib.stamp, category: category, favorites: category == watchlist ? marks.favorites : [])) {
            guard let titles, category != all else { return }
            let c = category, ids = listed(marks)
            filtered = await Task.detached { c == watchlist ? pick(ids, from: titles) : titles.filter { $0.category == c } }.value
        }
    }

    private func listed(_ marks: Marks) -> [String] { marks.favorites.filter { $0.hasPrefix(kind.prefix) }.map { String($0.dropFirst(3)) }.sorted() }

    private func rows(_ titles: [Title], _ marks: Marks) -> some View {
        ScrollView {
            LazyVStack(alignment: .leading, spacing: 22) {
                PersonalRows(kind: kind, titles: titles, recentIds: marks.recentIds(kind.prefix), listIds: listed(marks), marks: marks) { category = watchlist }
                ForEach(shelves) { s in PosterRow(name: s.name, items: s.items, total: s.total, marks: marks) { category = s.id } }
            }
            .padding(.top, 28).padding(.bottom, tabBarSpace)
        }
        .scrollFade()
    }

    private func grid(_ marks: Marks) -> some View {
        ScrollView {
            if filtered.isEmpty { Text(category == watchlist ? "Votre liste est vide. Restez appuyé sur une affiche pour l'ajouter ici." : "Cette catégorie est vide.").foregroundStyle(Lumos.secondary).padding(Lumos.edge) }
            LazyVGrid(columns: [GridItem(.adaptive(minimum: 104, maximum: 160), spacing: 12)], spacing: 12) { ForEach(filtered) { Poster(title: $0, marks: marks) } }
                .padding(.horizontal, Lumos.edge).padding(.top, 28).padding(.bottom, tabBarSpace)
        }
        .scrollFade()
    }
}

/// « Lectures récentes » et « À voir », recalculées seulement quand elles changent.
private struct PersonalRows: View {
    let kind: Kind, titles: [Title], recentIds: [String], listIds: [String], marks: Marks
    let openList: () -> Void
    @State private var recents: [Title] = []
    @State private var list: [Title] = []

    var body: some View {
        Group {
            if !recents.isEmpty { PosterRow(name: "Lectures récentes", items: recents, total: recents.count, marks: marks) {} }
            if !list.isEmpty { PosterRow(name: "À voir", items: Array(list.prefix(24)), total: list.count, marks: marks, more: openList) }
            Color.clear.frame(height: 0).padding(.bottom, -22).accessibilityHidden(true)
        }
        .task(id: [recentIds, listIds]) {
            let t = titles, r = recentIds, l = listIds
            (recents, list) = await Task.detached { (pick(r, from: t), pick(l, from: t)) }.value
        }
    }
}

struct Poster: View {
    let title: Title, marks: Marks
    @Environment(Repository.self) private var repo
    var body: some View {
        NavigationLink(value: title.target) {
            Color.clear.aspectRatio(2 / 3, contentMode: .fit)
                .overlay { RemoteImage(url: title.poster) { Text(title.name).font(.labelLarge).foregroundStyle(Lumos.secondary).multilineTextAlignment(.center).lineLimit(5).padding(10) } }
                .overlay { WatchMarks(watched: marks.isWatched(title.mark), progress: marks.progress(title.mark), toWatch: marks.isFavorite(title.mark)) }
                .clipped()
        }
        .buttonStyle(TileStyle(radius: 14)).accessibilityLabel(title.name)
        .contextMenu {
            let listed = marks.isFavorite(title.mark)
            Button(listed ? "Retirer d'À voir" : "Ajouter à À voir", systemImage: "binoculars") { repo.prefs.toggleFavorite(title.mark) }
            if title.mark.hasPrefix("mv:") {
                let seen = marks.isWatched(title.mark)
                Button(seen ? "Marquer comme non vu" : "Marquer comme vu", systemImage: seen ? "arrow.uturn.backward" : "checkmark.circle") { repo.prefs.setWatched([title.mark], !seen) }
            }
        }
    }
}

struct PosterRow: View {
    let name: String, items: [Title], total: Int, marks: Marks
    var more: () -> Void = {}
    var body: some View {
        VStack(alignment: .leading, spacing: 12) {
            HStack {
                SectionTitle(name)
                Spacer()
                if total > items.count { Button(action: more) { HStack(spacing: 4) { Text("Tout voir"); Image(systemName: "chevron.right").font(.system(size: 11, weight: .semibold)) }.font(.bodyMedium).foregroundStyle(Lumos.tertiary).frame(minHeight: 30).contentShape(.rect) } }
            }
            .padding(.horizontal, Lumos.edge)
            ScrollView(.horizontal, showsIndicators: false) {
                LazyHStack(spacing: 12) {
                    ForEach(items) { Poster(title: $0, marks: marks).frame(width: 112) }
                    if total > items.count {
                        Button(action: more) { Text("Tout voir\n\(formatCount(total))").font(.titleMedium).foregroundStyle(Lumos.secondary).multilineTextAlignment(.center).frame(width: 112, height: 168) }.buttonStyle(TileStyle(radius: 14))
                    }
                }
                .padding(.horizontal, Lumos.edge)
            }
            .frame(height: 168)
        }
    }
}

struct SearchScreen: View {
    let active: Bool
    @Environment(Repository.self) private var repo
    @Environment(Navigator.self) private var nav
    @State private var query = ""
    @State private var searched = ""
    @State private var channels: [Channel] = []
    @State private var movies: [Title] = []
    @State private var series: [Title] = []
    @FocusState private var focused: Bool

    var body: some View {
        let marks = repo.prefs.marks
        VStack(spacing: 0) {
            HStack(spacing: 12) {
                Image(systemName: "magnifyingglass").font(.system(size: 18)).opacity(0.6)
                TextField("", text: $query, prompt: Text("Chaînes, films, séries…").foregroundStyle((focused ? Color.black : .white).opacity(0.5)))
                    .font(.titleLarge).focused($focused).autocorrectionDisabled().submitLabel(.search).tint(focused ? .black : .white).accessibilityLabel("Rechercher")
                if !query.isEmpty { Button { query = ""; focused = true } label: { Image(systemName: "xmark.circle.fill").opacity(0.5).frame(width: 32, height: 32) }.accessibilityLabel("Effacer") }
            }
            .foregroundStyle(focused ? .black : .white).padding(.leading, 20).padding(.trailing, 12).frame(height: 54)
            .background(focused ? Lumos.focus : Lumos.glass, in: .capsule).overlay(Capsule().strokeBorder(focused ? .clear : Lumos.border, lineWidth: 1))
            .contentShape(.capsule).onTapGesture { focused = true }
            .padding(.horizontal, Lumos.edge).padding(.top, 12)
            ScrollView {
                VStack(alignment: .leading, spacing: 24) {
                    if !channels.isEmpty {
                        VStack(alignment: .leading, spacing: 12) {
                            SectionTitle("Chaînes").padding(.horizontal, Lumos.edge)
                            ScrollView(.horizontal, showsIndicators: false) {
                                LazyHStack(spacing: 12) { ForEach(channels) { ch in ChannelTile(channel: ch, favorite: marks.isFavorite(ch.key)) { nav.play(channels.map(\.playable), channels.firstIndex(of: ch) ?? 0) }.frame(width: 118) } }.padding(.horizontal, Lumos.edge)
                            }
                            .frame(height: 94)
                        }
                    }
                    if !movies.isEmpty { PosterRow(name: "Films", items: movies, total: movies.count, marks: marks) }
                    if !series.isEmpty { PosterRow(name: "Séries", items: series, total: series.count, marks: marks) }
                    if searched.count >= 2, channels.isEmpty, movies.isEmpty, series.isEmpty { Text("Aucun résultat pour « \(searched) »").foregroundStyle(Lumos.secondary).padding(.horizontal, Lumos.edge) }
                }
                .padding(.top, 28).padding(.bottom, tabBarSpace)
            }
            .scrollDismissesKeyboard(.immediately).scrollFade()
        }
        .onChange(of: active, initial: true) { _, on in focused = on && query.isEmpty }
        .task(id: query) {
            try? await Task.sleep(for: .milliseconds(300))
            if Task.isCancelled { return }
            let r = await repo.search(query)
            if Task.isCancelled { return }
            channels = r.channels; movies = Kind.movies.titles(r); series = Kind.series.titles(r)
            searched = query.trimmingCharacters(in: .whitespaces)
        }
    }
}
