import Foundation

/// Analyse une playlist M3U / M3U8 étendue.
enum M3uParser {
    struct Result { var epg: String?; var library = Library() }

    private static let attribute = try! NSRegularExpression(pattern: #"([\w-]+)="([^"]*)""#)
    private static let video = try! NSRegularExpression(pattern: #"\.(mp4|mkv|avi|mov)(\?.*)?$"#, options: .caseInsensitive)

    private static func attributes(_ line: String) -> [String: String] {
        let n = line as NSString
        var out: [String: String] = [:]
        for m in attribute.matches(in: line, range: NSRange(location: 0, length: n.length)) {
            out[n.substring(with: m.range(at: 1)).lowercased()] = n.substring(with: m.range(at: 2))
        }
        return out
    }

    static func parse(_ data: Data) -> Result {
        var result = Result()
        var live: [String: String] = [:], vod: [String: String] = [:]
        var attrs: [String: String] = [:], name: String?, group: String?
        let text = String(decoding: data, as: UTF8.self)
        text.enumerateLines { raw, _ in
            let line = raw.trimmingCharacters(in: .whitespaces)
            if line.isEmpty { return }
            if line.hasPrefix("#EXTM3U") { let a = attributes(line); result.epg = a["url-tvg"] ?? a["x-tvg-url"]; return }
            if line.hasPrefix("#EXTINF") {
                attrs = attributes(line)
                name = (line.range(of: "\",", options: .backwards) ?? line.range(of: ",", options: .backwards)).map { String(line[$0.upperBound...]).trimmingCharacters(in: .whitespaces) }
                return
            }
            if line.hasPrefix("#EXTGRP:") { group = String(line.dropFirst(8)).trimmingCharacters(in: .whitespaces); return }
            if line.hasPrefix("#") { return }

            func filled(_ s: String?) -> String? { s.flatMap { $0.trimmingCharacters(in: .whitespaces).isEmpty ? nil : $0 } }
            let title = filled(name) ?? filled(attrs["tvg-name"]) ?? line.components(separatedBy: "/").last ?? line
            let g = filled(attrs["group-title"]) ?? filled(group) ?? "Sans catégorie"
            let isVod = line.contains("/movie/") || line.contains("/series/") || video.firstMatch(in: line, range: NSRange(line.startIndex..., in: line)) != nil
            if isVod {
                if vod[g] == nil { vod[g] = "m\(vod.count)"; result.library.vodCategories.append(Category(id: vod[g]!, name: g)) }
                result.library.movies.append(Movie(id: "m\(result.library.movies.count)", name: title, poster: filled(attrs["tvg-logo"]), categoryId: vod[g]!, url: line, rating: nil, year: nil))
            } else {
                if live[g] == nil { live[g] = "c\(live.count)"; result.library.liveCategories.append(Category(id: live[g]!, name: g)) }
                let n = result.library.channels.count
                result.library.channels.append(Channel(id: "l\(n)", name: title, logo: filled(attrs["tvg-logo"]), categoryId: live[g]!, url: line,
                                                       epgId: filled(attrs["tvg-id"]) ?? attrs["tvg-name"], number: attrs["tvg-chno"].flatMap(Int.init) ?? n + 1))
            }
            attrs = [:]; name = nil; group = nil
        }
        return result
    }
}

/// Lecture d'un guide XMLTV : seuls les programmes d'il y a 3 h à dans 24 h, pour les chaînes connues, sont gardés.
final class XmltvParser: NSObject, XMLParserDelegate {
    private var wanted: [String: String] = [:]
    private var out: [String: [Programme]] = [:]
    private var channel: String?, start = Date.now, end = Date.now
    private var title = "", desc = "", reading: String?
    private let from = Date.now.addingTimeInterval(-3 * 3600), to = Date.now.addingTimeInterval(24 * 3600)
    private let zoned = XmltvParser.formatter("yyyyMMddHHmmss Z"), plain = XmltvParser.formatter("yyyyMMddHHmmss")

    private static func formatter(_ f: String) -> DateFormatter {
        let d = DateFormatter(); d.locale = Locale(identifier: "en_US_POSIX"); d.dateFormat = f; return d
    }

    static func parse(_ data: Data, wanted ids: Set<String>) -> [String: [Programme]] {
        let p = XmltvParser()
        for id in ids { p.wanted[id.lowercased()] = id }
        let x = XMLParser(data: Http.gunzip(data)); x.delegate = p; x.parse()
        return p.out.mapValues { $0.sorted { $0.start < $1.start } }
    }

    private func date(_ s: String?) -> Date? { s.flatMap { zoned.date(from: $0.trimmingCharacters(in: .whitespaces)) ?? plain.date(from: String($0.prefix(14))) } }

    func parser(_ parser: XMLParser, didStartElement name: String, namespaceURI: String?, qualifiedName: String?, attributes a: [String: String]) {
        switch name {
        case "programme":
            channel = nil; title = ""; desc = ""
            if let c = a["channel"], let key = wanted[c.lowercased()], let s = date(a["start"]), let e = date(a["stop"]), e >= from, s <= to { channel = key; start = s; end = e }
        case "title" where channel != nil && title.isEmpty, "desc" where channel != nil && desc.isEmpty: reading = name
        default: break
        }
    }
    func parser(_ parser: XMLParser, foundCharacters s: String) {
        if reading == "title" { title += s } else if reading == "desc" { desc += s }
    }
    func parser(_ parser: XMLParser, didEndElement name: String, namespaceURI: String?, qualifiedName: String?) {
        if name == reading { reading = nil }
        if name == "programme", let c = channel { out[c, default: []].append(Programme(title: title, description: desc.isEmpty ? nil : desc, start: start, end: end)); channel = nil }
    }
}

/// Une même chaîne existe souvent en plusieurs qualités (« TF1 FHD », « TF1 HD », « TF1 SD », « TF1 H265 »).
enum Variants {
    private static let quality = #"(?i)\b(UHD|4K|8K|FHD|HD|SD|LQ|H\.?265|HEVC|H\.?264|RAW|\d{2}\s?FPS|(1080|720|576|480)P?)\b"#

    private static func base(_ name: String) -> String {
        name.replacingOccurrences(of: quality, with: " ", options: .regularExpression)
            .replacingOccurrences(of: #"[^\p{L}\p{N}+]+"#, with: " ", options: .regularExpression).trimmingCharacters(in: .whitespaces).lowercased()
    }

    /// Débit relatif estimé d'après le nom.
    private static func weight(_ name: String) -> Int {
        func has(_ t: String...) -> Bool { t.contains { name.range(of: "(?i)\\b\(NSRegularExpression.escapedPattern(for: $0))\\b", options: .regularExpression) != nil } }
        if has("LQ", "480P") { return 0 }
        if has("SD", "576P") { return 1 }
        if has("H265", "H.265", "HEVC") { return has("4K", "UHD") ? 5 : 2 }
        if has("4K", "UHD", "8K") { return 6 }
        if has("FHD", "1080P", "1080", "RAW") { return 4 }
        return 3
    }

    static func label(_ c: Channel) -> String {
        switch weight(c.name) { case 0, 1: "SD"; case 2: "H265"; case 3: "HD"; case 4: "Full HD"; default: "4K" }
    }

    /// Versions plus légères de la chaîne, de la plus proche en qualité à la plus légère. À appeler hors du fil principal.
    static func lighter(_ channel: Channel, in all: [Channel]) -> [Channel] {
        let key = base(channel.name)
        guard key.count >= 2, let word = key.split(separator: " ").first.map(String.init) else { return [] }
        let w = weight(channel.name)
        // Le premier mot écarte l'essentiel de la liste avant le calcul complet.
        return all.filter { $0.id != channel.id && $0.name.range(of: word, options: .caseInsensitive) != nil && base($0.name) == key && weight($0.name) < w }
            .sorted { weight($0.name) > weight($1.name) }
    }
}
