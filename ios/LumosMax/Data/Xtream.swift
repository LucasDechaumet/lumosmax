import Foundation

typealias JSON = [String: Any]

extension Dictionary where Key == String, Value == Any {
    /// Les serveurs renvoient tantôt des nombres, tantôt du texte.
    func s(_ key: String) -> String {
        switch self[key] {
        case let v as String: v
        case let v as NSNumber: v.stringValue
        default: ""
        }
    }
    func opt(_ key: String) -> String? {
        let v = s(key).trimmingCharacters(in: .whitespacesAndNewlines)
        return v.isEmpty || v == "null" ? nil : v
    }
    func int(_ key: String) -> Int? { Int(s(key)) }
}

/// Client de l'API Xtream Codes (player_api.php).
struct XtreamClient {
    let base: String, user: String, pass: String
    let profile: String?
    var liveExt = "ts"
    /// Vrai : ignore le catalogue gardé sur l'appareil.
    var refresh = false

    init(server: String, user: String, pass: String, profile: String?, liveExt: String, refresh: Bool) {
        var b = server
        while b.hasSuffix("/") { b.removeLast() }
        base = b; self.user = user; self.pass = pass; self.profile = profile; self.liveExt = liveExt; self.refresh = refresh
    }

    private static let safe = CharacterSet(charactersIn: "ABCDEFGHIJKLMNOPQRSTUVWXYZabcdefghijklmnopqrstuvwxyz0123456789-._~")
    private func enc(_ s: String) -> String { s.addingPercentEncoding(withAllowedCharacters: Self.safe) ?? s }

    private func api(_ action: String? = nil, _ params: [(String, String)] = []) -> String {
        var s = "\(base)/player_api.php?username=\(enc(user))&password=\(enc(pass))"
        if let action { s += "&action=\(action)" }
        for (k, v) in params { s += "&\(k)=\(enc(v))" }
        return s
    }

    private func object(_ url: String) async throws -> JSON {
        guard let o = try? JSONSerialization.jsonObject(with: await Http.data(url)) as? JSON else { throw AppError("Réponse inattendue du serveur.") }
        return o
    }

    private func list(_ action: String) async throws -> [JSON] {
        if !refresh, let profile, let kept = CatalogCache.read(profile, action), let a = try? JSONSerialization.jsonObject(with: kept) as? [JSON] { return a }
        let data = try await Http.data(api(action))
        guard let a = (try? JSONSerialization.jsonObject(with: data)) as? [Any] else { return [] }
        if let profile { CatalogCache.write(profile, action, data) }
        return a.compactMap { $0 as? JSON }
    }

    func authenticate() async throws -> AccountInfo {
        let data = try await Http.data(api())
        guard let json = (try? JSONSerialization.jsonObject(with: data)) as? JSON, let info = json["user_info"] as? JSON else { throw AppError("Réponse du serveur invalide") }
        if info.int("auth") == 0 { throw AppError("Identifiants refusés") }
        let status = info.s("status")
        if !status.isEmpty, status.lowercased() != "active" { throw AppError("Compte \(status)") }
        return AccountInfo(status: status.isEmpty ? "Active" : status, expiry: Double(info.s("exp_date")).map { Date(timeIntervalSince1970: $0) }, maxConnections: info.s("max_connections"))
    }

    func categories(_ kind: String) async throws -> [Category] {
        try await list("get_\(kind)_categories").map { Category(id: $0.s("category_id"), name: $0.s("category_name")) }
    }

    func liveStreams() async throws -> [Channel] {
        try await list("get_live_streams").enumerated().map { i, o in
            let id = o.s("stream_id")
            return Channel(id: id, name: o.s("name"), logo: o.opt("stream_icon"), categoryId: o.s("category_id"),
                           url: "\(base)/live/\(enc(user))/\(enc(pass))/\(id).\(liveExt)", epgId: o.opt("epg_channel_id"), number: o.int("num") ?? i + 1)
        }
    }

    private func rating(_ o: JSON) -> String? { o.opt("rating").flatMap { $0 == "0" ? nil : $0 } }
    private func year(_ o: JSON) -> String? { o.opt("year") ?? o.opt("releaseDate").map { String($0.prefix(4)) } }

    func vodStreams() async throws -> [Movie] {
        try await list("get_vod_streams").map { o in
            let id = o.s("stream_id")
            return Movie(id: id, name: o.s("name"), poster: o.opt("stream_icon"), categoryId: o.s("category_id"),
                         url: "\(base)/movie/\(enc(user))/\(enc(pass))/\(id).\(o.opt("container_extension") ?? "mp4")", rating: rating(o), year: year(o))
        }
    }

    func series() async throws -> [Series] {
        try await list("get_series").map { o in
            Series(id: o.s("series_id"), name: o.s("name"), poster: o.opt("cover"), categoryId: o.s("category_id"), plot: o.opt("plot"), rating: rating(o), year: year(o))
        }
    }

    private func backdrop(_ info: JSON) -> String? {
        let v = (info["backdrop_path"] as? [Any])?.first as? String ?? info["backdrop_path"] as? String
        return v.flatMap { $0.isEmpty ? nil : $0 }
    }

    func movieInfo(_ id: String) async throws -> MovieDetail {
        let info = try await object(api("get_vod_info", [("vod_id", id)]))["info"] as? JSON ?? [:]
        return MovieDetail(backdrop: backdrop(info), plot: info.opt("plot") ?? info.opt("description"), genre: info.opt("genre"),
                           cast: info.opt("cast") ?? info.opt("actors"), director: info.opt("director"), duration: info.opt("duration"))
    }

    func seriesInfo(_ series: Series) async throws -> SeriesDetail {
        let json = try await object(api("get_series_info", [("series_id", series.id)]))
        let info = json["info"] as? JSON ?? [:]
        var raw: [(Int, [JSON])] = []
        if let o = json["episodes"] as? JSON { raw = o.compactMap { k, v in (v as? [JSON]).map { (Int(k) ?? 0, $0) } } }
        else if let a = json["episodes"] as? [Any] { raw = a.enumerated().compactMap { i, v in (v as? [JSON]).map { (i + 1, $0) } } }
        let seasons = raw.sorted { $0.0 < $1.0 }.map { number, list in
            (number: number, episodes: list.map { e in
                let id = e.s("id"), i = e["info"] as? JSON ?? [:]
                return Episode(id: id, title: e.s("title"), season: e.int("season") ?? number, number: e.int("episode_num") ?? 0,
                               url: "\(base)/series/\(enc(user))/\(enc(pass))/\(id).\(e.opt("container_extension") ?? "mp4")",
                               plot: i.opt("plot"), image: i.opt("movie_image"), duration: i.opt("duration"))
            }.sorted { $0.number < $1.number })
        }
        return SeriesDetail(backdrop: backdrop(info), plot: info.opt("plot") ?? series.plot, genre: info.opt("genre"), cast: info.opt("cast"), seasons: seasons)
    }

    /// Programme en cours et suivants (titres encodés en base64 par l'API).
    func shortEpg(_ id: String) async throws -> [Programme] {
        let json = try await object(api("get_short_epg", [("stream_id", id), ("limit", "4")]))
        func text(_ s: String) -> String {
            (Data(base64Encoded: s, options: .ignoreUnknownCharacters).flatMap { String(data: $0, encoding: .utf8) } ?? s).trimmingCharacters(in: .whitespacesAndNewlines)
        }
        return (json["epg_listings"] as? [JSON] ?? []).compactMap { o in
            guard let start = Double(o.s("start_timestamp")), let end = Double(o.s("stop_timestamp")) else { return nil }
            let d = text(o.s("description"))
            return Programme(title: text(o.s("title")), description: d.isEmpty ? nil : d, start: Date(timeIntervalSince1970: start), end: Date(timeIntervalSince1970: end))
        }.filter { $0.end > .now }
    }
}
