import SwiftUI

/// Sans barre de navigation, iOS coupe le retour en glissant depuis le bord : on le rétablit.
extension UINavigationController: @retroactive UIGestureRecognizerDelegate {
    override open func viewDidLoad() { super.viewDidLoad(); interactivePopGestureRecognizer?.delegate = self }
    public func gestureRecognizerShouldBegin(_ g: UIGestureRecognizer) -> Bool { viewControllers.count > 1 }
}

/// L'image en tête, qui se fond dans le noir ; le texte passe dessus.
private struct DetailPage<Content: View>: View {
    let backdrop: String?, poster: String?
    @ViewBuilder let content: Content
    @Environment(\.dismiss) private var dismiss

    var body: some View {
        GeometryReader { g in
            let height = min(g.size.height * 0.52, g.size.width * 1.15)
            ScrollView {
                VStack(alignment: .leading, spacing: 0) {
                    Color.clear.frame(height: height).overlay {
                        RemoteImage(url: backdrop ?? poster, side: 1400) { Color.clear }.frame(width: g.size.width, height: height).clipped()
                    }
                    .mask(LinearGradient(stops: [.init(color: .black, location: 0), .init(color: .black, location: 0.45), .init(color: .clear, location: 1)], startPoint: .top, endPoint: .bottom))
                    .accessibilityHidden(true)
                    content.padding(.top, -height * 0.2)
                }
                .padding(.bottom, 40)
            }
            .ignoresSafeArea(edges: .top)
        }
        .background { Ambient(artwork: poster ?? backdrop) }
        .foregroundStyle(.white)
        .overlay(alignment: .topLeading) {
            Button { dismiss() } label: {
                Image(systemName: "chevron.left").font(.system(size: 18, weight: .medium)).frame(width: 44, height: 44)
                    .background(.ultraThinMaterial, in: .circle).overlay(Circle().strokeBorder(Lumos.border, lineWidth: 1)).contentShape(.circle)
            }
            .accessibilityLabel("Retour").padding(.leading, Lumos.edge).padding(.top, 4)
        }
        .toolbar(.hidden, for: .navigationBar)
    }
}

private struct ActionPills: View {
    let key: String, inList: Bool
    @Environment(Repository.self) private var repo
    var body: some View { Pill(inList ? "Dans À voir" : "À voir", icon: "binoculars.fill", selected: inList, wide: true) { repo.prefs.toggleFavorite(key) } }
}

struct MovieScreen: View {
    let movie: Movie
    @Environment(Repository.self) private var repo
    @Environment(Navigator.self) private var nav
    @State private var detail: MovieDetail?
    @State private var full = false

    var body: some View {
        let key = "mv:\(movie.id)", marks = repo.prefs.marks, watched = marks.isWatched(key), resume = repo.prefs.resume(key)
        let item = Playable(url: movie.url, title: movie.name, logo: movie.poster, key: key)
        DetailPage(backdrop: detail?.backdrop, poster: movie.poster) {
            VStack(alignment: .leading, spacing: 14) {
                Text(movie.name).font(.displayLarge).lineLimit(3).minimumScaleFactor(0.7).accessibilityAddTraits(.isHeader)
                Overline(metaLine(movie.year, detail?.duration, detail?.genre, formatRating(movie.rating)))
                VStack(spacing: 10) {
                    Pill(resume > 0 ? "Reprendre à \(time(resume))" : watched ? "Revoir" : "Lecture", icon: "play.fill", prominent: true, wide: true) { nav.play([item]) }
                    if resume > 0 { Pill("Depuis le début", icon: "arrow.counterclockwise", wide: true) { repo.prefs.restart(key); nav.play([item]) } }
                    HStack(spacing: 10) {
                        ActionPills(key: key, inList: marks.isFavorite(key))
                        Pill(watched ? "Déjà vu" : "Marquer vu", icon: watched ? "checkmark.circle.fill" : "checkmark.circle", selected: watched, wide: true) { repo.prefs.setWatched([key], !watched) }
                    }
                    if let p = marks.progress(key) { ProgressLine(value: p).padding(.top, 6) }
                }
                .padding(.vertical, 6)
                if let plot = detail?.plot {
                    Text(plot).foregroundStyle(Lumos.secondary).lineSpacing(3).lineLimit(full ? nil : 6).contentShape(.rect).onTapGesture { withAnimation { full.toggle() } }
                }
                if let cast = detail?.cast { Text("Avec \(cast)").font(.bodySmall).foregroundStyle(Lumos.tertiary).lineLimit(full ? nil : 2) }
                if let director = detail?.director { Text("De \(director)").font(.bodySmall).foregroundStyle(Lumos.tertiary) }
            }
            .padding(.horizontal, Lumos.edge).frame(maxWidth: 640, alignment: .leading)
        }
        .task { detail = await repo.detail(movie) }
    }
}

struct SeriesScreen: View {
    let series: Series
    @Environment(Repository.self) private var repo
    @Environment(Navigator.self) private var nav
    @State private var detail: SeriesDetail?
    @State private var error: String?
    @State private var season = -1
    @State private var full = false

    private func key(_ e: Episode) -> String { "ep:\(series.id):\(e.id)" }

    /// Épisode à proposer : celui en cours, sinon le premier non vu après le dernier regardé.
    private func next(_ d: SeriesDetail) -> Episode? {
        let all = d.all, h = repo.prefs.history, marks = repo.prefs.marks
        guard let last = all.max(by: { (h[key($0)]?.at ?? 0) < (h[key($1)]?.at ?? 0) }), let state = h[key(last)], state.at > 0 else { return all.first }
        if !state.watched || state.position > 0 { return last }
        let i = all.firstIndex(of: last)!
        return all[(i + 1)...].first { !marks.isWatched(key($0)) } ?? all.first { !marks.isWatched(key($0)) } ?? all.first
    }

    var body: some View {
        let marks = repo.prefs.marks, mark = "sr:\(series.id)"
        DetailPage(backdrop: detail?.backdrop, poster: series.poster) {
            VStack(alignment: .leading, spacing: 14) {
                Group {
                    Overline(metaLine(series.year, detail?.genre, formatRating(series.rating), detail.map { "\($0.seasons.count) saison\($0.seasons.count > 1 ? "s" : "")" }))
                    Text(series.name).font(.displayLarge).lineLimit(3).minimumScaleFactor(0.7).accessibilityAddTraits(.isHeader)
                    if let d = detail, let e = next(d) {
                        let resume = repo.prefs.resume(key(e))
                        Pill("\(resume > 0 ? "Reprendre" : "Lecture")  ·  S\(e.season) É\(e.number)", icon: "play.fill", prominent: true, wide: true) { play(e, d) }
                    }
                    ActionPills(key: mark, inList: marks.isFavorite(mark))
                    if let plot = detail?.plot ?? series.plot { Text(plot).foregroundStyle(Lumos.secondary).lineSpacing(3).lineLimit(full ? nil : 4).contentShape(.rect).onTapGesture { withAnimation { full.toggle() } } }
                }
                .padding(.horizontal, Lumos.edge)
                if let error { Text("Impossible de charger les épisodes : \(error)").foregroundStyle(Lumos.live).padding(.horizontal, Lumos.edge) }
                else if let d = detail {
                    if d.seasons.isEmpty { Text("Aucun épisode disponible").foregroundStyle(Lumos.tertiary).padding(.horizontal, Lumos.edge) } else { episodes(d, marks) }
                } else { Spinner(size: 30).frame(maxWidth: .infinity).padding(30) }
            }
            .frame(maxWidth: 760, alignment: .leading)
        }
        .task {
            do {
                let d = try await repo.detail(series)
                detail = d
                repo.prefs.setEpisodeCount(series.id, d.all.count)
                let e = next(d)
                season = d.seasons.first { s in e.map { s.episodes.contains($0) } ?? false }?.number ?? d.seasons.first?.number ?? -1
            } catch { if !Task.isCancelled { self.error = error.localizedDescription } }
        }
    }

    private func play(_ e: Episode, _ d: SeriesDetail) {
        // Toute la série à la suite : la fin d'une saison enchaîne sur la suivante.
        let all = d.all
        nav.play(all.map { Playable(url: $0.url, title: series.name, subtitle: "S\($0.season) · É\($0.number) — \($0.shortTitle)", logo: series.poster, key: key($0)) }, all.firstIndex(of: e) ?? 0)
    }

    @ViewBuilder private func episodes(_ d: SeriesDetail, _ marks: Marks) -> some View {
        let list = d.seasons.first { $0.number == season }?.episodes ?? []
        let done = !list.isEmpty && list.allSatisfy { marks.isWatched(key($0)) }
        ScrollView(.horizontal, showsIndicators: false) {
            HStack(spacing: 8) {
                ForEach(d.seasons, id: \.number) { s in
                    Pill("Saison \(s.number)", icon: s.episodes.allSatisfy { marks.isWatched(key($0)) } ? "checkmark" : nil, selected: s.number == season) { season = s.number }
                }
                Pill(done ? "Saison vue" : "Marquer la saison vue", icon: done ? "checkmark.circle.fill" : "checkmark.circle", selected: done) { repo.prefs.setWatched(list.map(key), !done) }
            }
            .padding(.horizontal, Lumos.edge)
        }
        .padding(.top, 6)
        LazyVStack(spacing: 14) {
            ForEach(list) { e in
                let seen = marks.isWatched(key(e))
                Button { play(e, d) } label: {
                    HStack(spacing: 14) {
                        Color.clear.frame(width: 142, height: 80)
                            .overlay { RemoteImage(url: e.image) { Image(systemName: "play.rectangle").font(.system(size: 22, weight: .light)).foregroundStyle(Lumos.tertiary) } }
                            .overlay { LinearGradient(colors: [.clear, .black.opacity(0.7)], startPoint: .center, endPoint: .bottom) }
                            .overlay(alignment: .bottomLeading) { Text("\(e.number)").font(.headlineLarge).padding(.leading, 10).padding(.bottom, marks.progress(key(e)) == nil ? 4 : 12) }
                            .overlay { WatchMarks(watched: seen, progress: marks.progress(key(e))) }
                            .clipShape(.rect(cornerRadius: 14))
                        VStack(alignment: .leading, spacing: 4) {
                            Text(e.shortTitle).font(.titleMedium).lineLimit(2)
                            if let t = e.duration { Text(t).font(.bodySmall).foregroundStyle(Lumos.tertiary) }
                        }
                        Spacer(minLength: 0)
                    }
                    .multilineTextAlignment(.leading).contentShape(.rect)
                }
                .buttonStyle(.plain)
                .contextMenu { Button(seen ? "Marquer comme non vu" : "Marquer comme vu", systemImage: seen ? "arrow.uturn.backward" : "checkmark.circle") { repo.prefs.setWatched([key(e)], !seen) } }
            }
        }
        .padding(.horizontal, Lumos.edge)
    }
}
