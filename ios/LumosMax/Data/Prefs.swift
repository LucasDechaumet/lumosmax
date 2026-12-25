import Foundation
import Observation
import Security

/// Un compte enregistré : ses identifiants, favoris, historique et réglages sont rangés à part.
struct Profile: Codable, Identifiable, Hashable {
    let id: String
    var name: String
    var color: Int
    var pin: String?
}

/// Avancement d'un contenu, en secondes. `at` = dernière lecture (0 : jamais lu ici, seulement marqué comme vu).
struct Progress: Codable, Hashable {
    var position: Double, duration: Double, at: Double, watched: Bool
    var fraction: Double { duration > 0 ? min(1, max(0, position / duration)) : 0 }
}

enum NetworkMode: String, CaseIterable {
    case auto, eco, max
    var label: String { switch self { case .auto: "Automatique"; case .eco: "Économe"; case .max: "Qualité maximale" } }
    var detail: String {
        switch self {
        case .auto: "Passe seule en qualité plus légère si l'image se coupe"
        case .eco: "Choisit la version la plus légère : idéal en 4G / 5G"
        case .max: "Ne change jamais la chaîne choisie"
        }
    }
}

enum Languages {
    static let targets: [(String, String)] = [
        ("fr", "Français"), ("en", "Anglais"), ("es", "Espagnol"), ("de", "Allemand"), ("it", "Italien"),
        ("pt", "Portugais"), ("nl", "Néerlandais"), ("ar", "Arabe"), ("tr", "Turc"),
    ]
    private static let long = ["eng": "en", "fre": "fr", "fra": "fr", "spa": "es", "ger": "de", "deu": "de", "ita": "it", "por": "pt", "dut": "nl", "nld": "nl", "ara": "ar", "tur": "tr"]

    /// « eng », « en-US », « fre » → code à 2 lettres ; nil si la langue n'est pas indiquée.
    static func normalize(_ code: String?) -> String? {
        guard let c = code?.lowercased().split(whereSeparator: { $0 == "-" || $0 == "_" }).first.map(String.init), !c.isEmpty, c != "und" else { return nil }
        return long[c] ?? c
    }
    static func name(_ code: String?) -> String? {
        guard let c = normalize(code) else { return nil }
        return Locale(identifier: "fr").localizedString(forLanguageCode: c).map { $0.prefix(1).uppercased() + $0.dropFirst() }
    }
}

/// Identifiants dans le trousseau : jamais en clair dans les réglages, ni dans les sauvegardes d'un autre appareil.
enum Vault {
    private static func query(_ id: String) -> [String: Any] {
        [kSecClass as String: kSecClassGenericPassword, kSecAttrService as String: "tv.lumio.lumosmax.source", kSecAttrAccount as String: id]
    }
    static func save(_ source: Source, for id: String) {
        guard let data = try? JSONEncoder().encode(source) else { return }
        SecItemDelete(query(id) as CFDictionary)
        var q = query(id)
        q[kSecValueData as String] = data
        q[kSecAttrAccessible as String] = kSecAttrAccessibleAfterFirstUnlockThisDeviceOnly
        SecItemAdd(q as CFDictionary, nil)
    }
    static func load(_ id: String) -> Source? {
        var q = query(id)
        q[kSecReturnData as String] = true
        var out: AnyObject?
        guard SecItemCopyMatching(q as CFDictionary, &out) == errSecSuccess, let data = out as? Data else { return nil }
        return try? JSONDecoder().decode(Source.self, from: data)
    }
    static func remove(_ id: String) { SecItemDelete(query(id) as CFDictionary) }
}

/// Stockage local. Les réglages et l'historique dépendent du profil actif.
/// Clés de contenu : « ch:id » chaîne, « mv:id » film, « sr:id » série, « ep:idSérie:idÉpisode » épisode.
@MainActor @Observable
final class Prefs {
    static let colors = 6
    @ObservationIgnored private let store = UserDefaults.standard
    private(set) var profiles: [Profile] = []
    private(set) var activeId: String?
    private(set) var favorites: Set<String> = []
    private(set) var history: [String: Progress] = [:]
    private(set) var episodeCounts: [String: Int] = [:]
    private(set) var marks = Marks()
    /// Augmente à chaque réglage modifié : les écrans qui les lisent se mettent à jour.
    private var version = 0

    var active: Profile? { profiles.first { $0.id == activeId } }

    init() {
        profiles = decode("profiles") ?? []
        let saved = store.string(forKey: "active")
        activate(profiles.first { $0.id == saved }?.id ?? profiles.first?.id)
    }

    private func decode<T: Decodable>(_ key: String) -> T? { store.data(forKey: key).flatMap { try? JSONDecoder().decode(T.self, from: $0) } }
    private func encode(_ value: some Encodable, _ key: String) { store.set(try? JSONEncoder().encode(value), forKey: key) }
    private func k(_ name: String) -> String { "\(activeId ?? "none").\(name)" }

    func activate(_ id: String?) {
        activeId = id
        store.set(id, forKey: "active")
        favorites = Set(store.stringArray(forKey: k("favs")) ?? [])
        history = decode(k("history")) ?? [:]
        episodeCounts = decode(k("counts")) ?? [:]
        version += 1
        refreshMarks()
    }

    private func refreshMarks() { marks = Marks(favorites: favorites, history: history, counts: episodeCounts) }

    func addProfile(_ name: String, _ source: Source) -> Profile {
        let used = Set(profiles.map(\.color))
        let color = (0..<Self.colors).first { !used.contains($0) } ?? profiles.count % Self.colors
        let p = Profile(id: "p\(Int(Date.now.timeIntervalSince1970 * 1000))", name: name.isEmpty ? "Profil \(profiles.count + 1)" : name, color: color)
        Vault.save(source, for: p.id)
        profiles.append(p); encode(profiles, "profiles")
        activate(p.id)
        return p
    }

    func update(_ profile: Profile) { profiles = profiles.map { $0.id == profile.id ? profile : $0 }; encode(profiles, "profiles") }

    func remove(_ id: String) {
        Vault.remove(id); CatalogCache.clear(id)
        for key in store.dictionaryRepresentation().keys where key.hasPrefix("\(id).") { store.removeObject(forKey: key) }
        profiles.removeAll { $0.id == id }; encode(profiles, "profiles")
        if activeId == id { activate(profiles.first?.id) }
    }

    var source: Source? { activeId.flatMap(Vault.load) }

    // Réglages

    private func get<T>(_ key: String, _ fallback: T) -> T { _ = version; return store.object(forKey: key) as? T ?? fallback }
    private func set(_ key: String, _ value: Any) { store.set(value, forKey: key); version += 1 }

    var liveFormat: String { get { get(k("liveFormat"), "ts") } set { set(k("liveFormat"), newValue) } }
    var audioLanguage: String { get { get(k("audioLang"), "") } set { set(k("audioLang"), newValue) } }
    var autoNext: Bool { get { get(k("autoNext"), true) } set { set(k("autoNext"), newValue) } }
    var skipSeconds: Int { get { get(k("skip"), 10) } set { set(k("skip"), newValue) } }
    var subtitleBackground: Bool { get { get(k("subBack"), true) } set { set(k("subBack"), newValue) } }
    var subtitleSize: Int { get { get(k("subSize"), 1) } set { set(k("subSize"), newValue) } }
    /// Langues de sous-titres voulues : la première en grand, la seconde en petit. Vide : désactivés.
    var subtitleLanguages: [String] {
        get { get(k("subLangs"), [String]()) }
        set {
            var seen = Set<String>()
            set(k("subLangs"), Array(newValue.filter { !$0.isEmpty && seen.insert($0).inserted }.prefix(2)))
        }
    }
    var networkMode: NetworkMode { get { NetworkMode(rawValue: get("network", "auto")) ?? .auto } set { set("network", newValue.rawValue) } }
    var intro: Bool { get { get("intro", true) } set { set("intro", newValue) } }
    var introSound: Bool { get { get("introSound", true) } set { set("introSound", newValue) } }
    /// Coin de la petite fenêtre du multi-écran.
    var pipCorner: Corner {
        get { Corner(right: get("pipRight", true), bottom: get("pipBottom", true)) }
        set { set("pipRight", newValue.right); set("pipBottom", newValue.bottom) }
    }

    // Favoris et historique

    func toggleFavorite(_ key: String) {
        if favorites.remove(key) == nil { favorites.insert(key) }
        store.set(Array(favorites), forKey: k("favs")); refreshMarks()
    }

    func resume(_ key: String?) -> Double { key.flatMap { history[$0]?.position } ?? 0 }

    /// Enregistre l'avancement ; au-delà du seuil (générique de fin), le contenu est « vu ».
    func record(_ key: String, _ position: Double = 0, _ duration: Double = 0) {
        let before = history[key], now = Date.now.timeIntervalSince1970
        if key.hasPrefix("ch:") { history[key] = Progress(position: 0, duration: 0, at: now, watched: false) }
        else {
            if duration <= 0 || (position < 30 && before == nil) { return }
            let done = position >= duration * (key.hasPrefix("ep:") ? 0.95 : 0.92)
            history[key] = Progress(position: done || position < 30 ? 0 : position, duration: duration, at: now, watched: done || before?.watched == true)
        }
        saveHistory()
    }

    func setWatched(_ keys: [String], _ watched: Bool) {
        for key in keys { history[key] = Progress(position: 0, duration: history[key]?.duration ?? 0, at: history[key]?.at ?? 0, watched: watched) }
        saveHistory()
    }

    func restart(_ key: String) { if history[key] != nil { history[key]!.position = 0; saveHistory() } }

    /// Efface lectures récentes, reprises et « déjà vu ». Les favoris et la liste À voir restent.
    func clearHistory() { history = [:]; saveHistory() }

    private func saveHistory() { encode(history, k("history")); refreshMarks() }

    func setEpisodeCount(_ series: String, _ count: Int) {
        guard episodeCounts[series] != count else { return }
        episodeCounts[series] = count; encode(episodeCounts, k("counts")); refreshMarks()
    }
}

/// Vue d'ensemble prête à afficher : quoi est vu, commencé, à voir, et dans quel ordre on l'a regardé.
struct Marks {
    var favorites: Set<String> = []
    private var watched: Set<String> = []
    private var started: [String: Double] = [:]
    /// Clés « ch: », « mv: » et « sr: », de la lecture la plus récente à la plus ancienne.
    private(set) var recent: [String] = []

    init() {}
    init(favorites: Set<String>, history: [String: Progress], counts: [String: Int]) {
        self.favorites = favorites
        var last: [String: Double] = [:], seen: [String: Int] = [:]
        for (k, p) in history {
            let series = k.hasPrefix("ep:") ? k.dropFirst(3).components(separatedBy: ":").dropLast().joined(separator: ":") : nil
            if p.watched { watched.insert(k); if let series { seen[series, default: 0] += 1 } }
            if p.position > 0 { started[k] = p.fraction }
            if p.at > 0 { let key = series.map { "sr:\($0)" } ?? k; last[key] = max(last[key] ?? 0, p.at) }
        }
        for (id, n) in seen { if let total = counts[id], total > 0, n >= total { watched.insert("sr:\(id)") } }
        recent = last.sorted { $0.value > $1.value }.map(\.key)
    }

    func isWatched(_ key: String) -> Bool { watched.contains(key) }
    func progress(_ key: String) -> Double? { started[key] }
    func isFavorite(_ key: String) -> Bool { favorites.contains(key) }
    func recentIds(_ prefix: String, _ max: Int = 20) -> [String] { recent.lazy.filter { $0.hasPrefix(prefix) }.prefix(max).map { String($0.dropFirst(prefix.count)) } }
}
