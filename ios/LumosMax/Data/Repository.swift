import Foundation
import Observation

enum LoadState: Equatable { case idle, loading(String), ready, error(String) }

@MainActor @Observable
final class Repository {
    let prefs = Prefs()
    private(set) var library = Library()
    private(set) var state = LoadState.idle
    private(set) var account: AccountInfo?

    @ObservationIgnored private var xtream: XtreamClient?
    @ObservationIgnored private var xmltv: [String: [Programme]] = [:]
    @ObservationIgnored private var epgCache: [String: (Date, [Programme])] = [:]
    @ObservationIgnored private var loaded: (profile: String, at: Date)?
    @ObservationIgnored private var opening: (id: String, task: Task<Bool, Never>)?

    var maxStreams: Int? { account.flatMap { Int($0.maxConnections) }.flatMap { $0 > 0 ? $0 : nil } }

    /// Commence à charger un profil sans attendre qu'il soit choisi à l'écran.
    func preload(_ p: Profile) { if opening == nil { start(p, refresh: false) } }

    /// Ouvre un profil, en profitant d'un chargement déjà lancé.
    func open(_ p: Profile, refresh: Bool = false) async -> Bool {
        if let o = opening {
            if o.id == p.id, !refresh { return await o.task.value }
            o.task.cancel(); _ = await o.task.value
        }
        return await start(p, refresh: refresh).value
    }

    @discardableResult private func start(_ p: Profile, refresh: Bool) -> Task<Bool, Never> {
        let task = Task { () -> Bool in
            defer { opening = nil }
            if prefs.activeId != p.id { prefs.activate(p.id) }
            // Le catalogue déjà en mémoire est réutilisé pendant quelques heures.
            if !refresh, let l = loaded, l.profile == p.id, Date.now.timeIntervalSince(l.at) < 6 * 3600 { state = .ready; return true }
            guard let source = prefs.source else { state = .error("Compte sans identifiants"); return false }
            guard await connect(source, profile: p.id, refresh: refresh) else { return false }
            loaded = (p.id, .now)
            return true
        }
        opening = (p.id, task)
        return task
    }

    /// Ajoute un compte après avoir vérifié qu'il fonctionne.
    func add(_ name: String, _ source: Source) async -> Bool {
        if let o = opening { o.task.cancel(); _ = await o.task.value }
        loaded = nil
        guard await connect(source, profile: nil, refresh: true) else { return false }
        loaded = (prefs.addProfile(name.trimmingCharacters(in: .whitespaces), source).id, .now)
        return true
    }

    private func connect(_ source: Source, profile: String?, refresh: Bool) async -> Bool {
        state = .loading("Connexion…")
        epgCache = [:]; xmltv = [:]
        do {
            switch source {
            case let .xtream(server, user, pass):
                try await loadXtream(XtreamClient(server: server, user: user, pass: pass, profile: profile, liveExt: profile == nil ? "ts" : prefs.liveFormat, refresh: refresh))
            case let .m3u(url, epg): try await loadM3u(url, epg)
            }
            try Task.checkCancellation()
            state = .ready
            return true
        } catch {
            if !Task.isCancelled { state = .error(friendly(error)) }
            return false
        }
    }

    private func loadXtream(_ client: XtreamClient) async throws {
        account = try await client.authenticate()
        xtream = client
        state = .loading("Chaînes…")
        var lib = Library()
        // Hors du fil principal : ces listes comptent des dizaines de milliers d'entrées.
        (lib.liveCategories, lib.channels) = try await Task.detached { (try await client.categories("live"), try await client.liveStreams()) }.value
        library = lib
        state = .loading("Films et séries…")
        let first = lib
        library = await Task.detached {
            var all = Library()
            all.liveCategories = first.liveCategories; all.channels = first.channels
            async let vodCats = try? client.categories("vod")
            async let movies = try? client.vodStreams()
            async let serCats = try? client.categories("series")
            async let series = try? client.series()
            all.vodCategories = await vodCats ?? []; all.movies = await movies ?? []
            all.seriesCategories = await serCats ?? []; all.series = await series ?? []
            return all
        }.value
    }

    private func loadM3u(_ url: String, _ epg: String?) async throws {
        xtream = nil; account = nil
        state = .loading("Lecture de la playlist…")
        let result = try await Task.detached { M3uParser.parse(Http.gunzip(try await Http.data(url))) }.value
        if result.library.channels.isEmpty, result.library.movies.isEmpty { throw AppError("Playlist vide ou invalide") }
        library = result.library
        if let guide = epg ?? result.epg {
            // Le guide peut être lourd : il arrive ensuite, sans retarder l'ouverture.
            let ids = Set(result.library.channels.compactMap(\.epgId)), stamp = result.library.stamp
            Task {
                let found = await Task.detached { (try? await Http.data(guide)).map { XmltvParser.parse($0, wanted: ids) } ?? [:] }.value
                if library.stamp == stamp { xmltv = found }
            }
        }
    }

    func epg(_ channel: Channel) async -> [Programme] {
        if let client = xtream {
            if let (at, list) = epgCache[channel.id], Date.now.timeIntervalSince(at) < 600 { return list.filter { $0.end > .now } }
            let list = (try? await client.shortEpg(channel.id)) ?? []
            epgCache[channel.id] = (.now, list)
            return list
        }
        return (channel.epgId.flatMap { xmltv[$0] } ?? []).filter { $0.end > .now }
    }

    func detail(_ movie: Movie) async -> MovieDetail { (try? await xtream?.movieInfo(movie.id)) ?? MovieDetail() }
    func detail(_ series: Series) async throws -> SeriesDetail {
        try await xtream?.seriesInfo(series) ?? SeriesDetail(backdrop: nil, plot: series.plot, genre: nil, cast: nil, seasons: [])
    }

    func search(_ query: String) async -> Library {
        let q = query.trimmingCharacters(in: .whitespaces), lib = library
        guard q.count >= 2 else { return Library() }
        return await Task.detached {
            // « amelie » trouve « Amélie ».
            func match(_ s: String) -> Bool { s.range(of: q, options: [.caseInsensitive, .diacriticInsensitive]) != nil }
            var out = Library()
            out.channels = Array(lib.channels.lazy.filter { match($0.name) }.prefix(60))
            out.movies = Array(lib.movies.lazy.filter { match($0.name) }.prefix(60))
            out.series = Array(lib.series.lazy.filter { match($0.name) }.prefix(60))
            return out
        }.value
    }

    /// Oublie le catalogue en mémoire (profil supprimé).
    func reset() {
        opening?.task.cancel(); opening = nil
        loaded = nil; xtream = nil; account = nil; xmltv = [:]; epgCache = [:]
        library = Library(); state = .idle
    }

    func clearError() { if case .error = state { state = .idle } }

    private func friendly(_ e: Error) -> String {
        if let u = e as? URLError {
            switch u.code {
            case .cannotFindHost, .dnsLookupFailed: return "Serveur introuvable. Vérifiez l'adresse."
            case .timedOut: return "Le serveur ne répond pas."
            case .notConnectedToInternet: return "Pas de connexion Internet."
            case .cannotConnectToHost: return "Connexion au serveur impossible."
            default: break
            }
        }
        return e.localizedDescription
    }
}
