import Foundation

/// Identifiants de connexion saisis par l'utilisateur.
enum Source: Codable, Equatable {
    case xtream(server: String, username: String, password: String)
    case m3u(url: String, epg: String?)
}

struct Category: Identifiable, Hashable { let id: String; let name: String }

struct Channel: Identifiable, Hashable {
    let id: String, name: String, logo: String?, categoryId: String, url: String, epgId: String?, number: Int
    var key: String { "ch:\(id)" }
    var playable: Playable { Playable(url: url, title: name, subtitle: "\(number)", logo: logo, isLive: true, channelId: id, key: key) }
}

struct Movie: Identifiable, Hashable {
    let id: String, name: String, poster: String?, categoryId: String, url: String, rating: String?, year: String?
}

struct Series: Identifiable, Hashable {
    let id: String, name: String, poster: String?, categoryId: String, plot: String?, rating: String?, year: String?
}

struct Episode: Identifiable, Hashable {
    let id: String, title: String, season: Int, number: Int, url: String, plot: String?, image: String?, duration: String?

    /// « Mindhunter - S01E01 - Épisode 1 » → « Épisode 1 ».
    var shortTitle: String {
        let t = title.replacingOccurrences(of: #"^.*?[Ss]\d+\s*[Ee]\d+\s*[-–:.]?\s*"#, with: "", options: .regularExpression)
        return t.trimmingCharacters(in: .whitespaces).isEmpty ? "Épisode \(number)" : t
    }
}

struct SeriesDetail {
    let backdrop: String?, plot: String?, genre: String?, cast: String?
    let seasons: [(number: Int, episodes: [Episode])]
    var all: [Episode] { seasons.flatMap(\.episodes) }
}

struct MovieDetail {
    var backdrop: String?, plot: String?, genre: String?, cast: String?, director: String?, duration: String?
}

struct Programme: Hashable {
    let title: String, description: String?, start: Date, end: Date
    func progress(_ now: Date = .now) -> Double {
        end <= start ? 0 : min(1, max(0, now.timeIntervalSince(start) / end.timeIntervalSince(start)))
    }
}

/// Élément lisible par le lecteur.
struct Playable: Hashable {
    var url: String
    let title: String
    var subtitle: String?
    var logo: String?
    var isLive = false
    var channelId: String?
    /// Identifiant dans l'historique (voir `Prefs`).
    var key: String?
}

struct AccountInfo { let status: String, expiry: Date?, maxConnections: String }

/// Contenu chargé depuis la source active, gardé en mémoire pendant la session.
struct Library {
    var liveCategories: [Category] = [], channels: [Channel] = []
    var vodCategories: [Category] = [], movies: [Movie] = []
    var seriesCategories: [Category] = [], series: [Series] = []
    /// Change à chaque chargement : sert à savoir si un calcul est encore valable.
    let stamp = UUID()
}

struct AppError: LocalizedError {
    let message: String
    init(_ message: String) { self.message = message }
    var errorDescription: String? { message }
}
