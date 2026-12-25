import SwiftUI

enum Tab: String, CaseIterable {
    case live, movies, series, search, settings
    var label: String { switch self { case .live: "TV"; case .movies: "Films"; case .series: "Séries"; case .search: "Recherche"; case .settings: "Réglages" } }
    var icon: String { switch self { case .live: "tv"; case .movies: "film"; case .series: "rectangle.stack"; case .search: "magnifyingglass"; case .settings: "gearshape" } }
}

struct HomeScreen: View {
    @State private var tab = Tab.live
    /// Un onglet n'est construit qu'à sa première ouverture, puis garde sa position.
    @State private var opened: Set<Tab> = [.live]
    @State private var path = NavigationPath()
    @State private var typing = false

    var body: some View {
        NavigationStack(path: $path) {
            ZStack(alignment: .bottom) {
                Ambient()
                ForEach(Tab.allCases, id: \.self) { t in
                    if opened.contains(t) {
                        Group {
                            switch t {
                            case .live: LiveScreen()
                            case .movies: CatalogScreen(kind: .movies)
                            case .series: CatalogScreen(kind: .series)
                            case .search: SearchScreen(active: tab == .search)
                            case .settings: SettingsScreen()
                            }
                        }
                        .opacity(tab == t ? 1 : 0).allowsHitTesting(tab == t).accessibilityHidden(tab != t)
                    }
                }
                if !typing { bar }
            }
            .toolbar(.hidden, for: .navigationBar)
            .navigationDestination(for: Title.Target.self) {
                switch $0 { case let .movie(m): MovieScreen(movie: m); case let .series(s): SeriesScreen(series: s) }
            }
        }
        .onReceive(NotificationCenter.default.publisher(for: UIResponder.keyboardWillShowNotification)) { _ in typing = true }
        .onReceive(NotificationCenter.default.publisher(for: UIResponder.keyboardWillHideNotification)) { _ in typing = false }
    }

    private var bar: some View {
        HStack(spacing: 4) {
            ForEach(Tab.allCases, id: \.self) { t in
                let on = tab == t, text = t != .search && t != .settings
                Button { opened.insert(t); withAnimation(.easeOut(duration: 0.2)) { tab = t } } label: {
                    HStack(spacing: 7) {
                        if !text { Image(systemName: t.icon).font(.system(size: 17, weight: .medium)) }
                        if text { Text(t.label).font(.titleSmall) }
                    }
                    .foregroundStyle(on ? Lumos.onFocus : Lumos.secondary)
                    .padding(.horizontal, text ? 17 : 14).frame(height: 44)
                    .background(on ? Lumos.focus : .clear, in: .capsule).contentShape(.capsule)
                }
                .buttonStyle(.plain).accessibilityLabel(t.label).accessibilityAddTraits(on ? .isSelected : [])
            }
        }
        .padding(5).background(.ultraThinMaterial, in: .capsule).background(.black.opacity(0.35), in: .capsule).overlay(Capsule().strokeBorder(Lumos.border, lineWidth: 1))
        .shadow(color: .black.opacity(0.5), radius: 18, y: 6).padding(.bottom, 6)
        .sensoryFeedback(.selection, trigger: tab)
    }
}

/// Place laissée sous le contenu pour la barre d'onglets flottante.
let tabBarSpace: CGFloat = 76
