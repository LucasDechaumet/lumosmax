import Foundation
import Compression

enum Http {
    static let userAgent = "LumosMax/0.5 (iOS)"

    private static let session: URLSession = {
        let c = URLSessionConfiguration.default
        c.timeoutIntervalForRequest = 60
        c.httpAdditionalHeaders = ["User-Agent": userAgent]
        c.urlCache = nil // les adresses contiennent les identifiants : rien n'est écrit sur le disque par le système
        c.requestCachePolicy = .reloadIgnoringLocalCacheData
        return URLSession(configuration: c)
    }()

    static func data(_ address: String) async throws -> Data {
        guard let url = URL(string: address), let scheme = url.scheme, ["http", "https"].contains(scheme) else { throw AppError("Adresse invalide.") }
        let (data, response) = try await session.data(from: url)
        if let code = (response as? HTTPURLResponse)?.statusCode, !(200..<300).contains(code) { throw AppError("HTTP \(code)") }
        guard !data.isEmpty else { throw AppError("Réponse vide") }
        return data
    }

    /// Certains guides TV sont livrés compressés (.gz) : le système ne les ouvre pas tout seul.
    static func gunzip(_ data: Data) -> Data {
        guard data.count > 18, data[data.startIndex] == 0x1f, data[data.startIndex + 1] == 0x8b else { return data }
        let bytes = [UInt8](data)
        let flags = bytes[3]
        var i = 10
        if flags & 4 != 0 { i += 2 + Int(bytes[i]) + Int(bytes[i + 1]) << 8 }
        if flags & 8 != 0 { while i < bytes.count, bytes[i] != 0 { i += 1 }; i += 1 }
        if flags & 16 != 0 { while i < bytes.count, bytes[i] != 0 { i += 1 }; i += 1 }
        if flags & 2 != 0 { i += 2 }
        guard i < bytes.count - 8 else { return data }
        let body = Data(bytes[i..<(bytes.count - 8)])
        return (try? (body as NSData).decompressed(using: .zlib) as Data) ?? data
    }
}

/// Le catalogue pèse souvent plusieurs dizaines de Mo : il est gardé quelques heures sur l'appareil, par profil.
enum CatalogCache {
    private static let maxAge: TimeInterval = 6 * 3600

    private static func folder(_ profile: String) -> URL {
        FileManager.default.urls(for: .cachesDirectory, in: .userDomainMask)[0].appendingPathComponent("catalogue/\(profile)", isDirectory: true)
    }

    static func read(_ profile: String, _ name: String) -> Data? {
        let file = folder(profile).appendingPathComponent(name)
        guard let date = (try? FileManager.default.attributesOfItem(atPath: file.path))?[.modificationDate] as? Date,
              Date.now.timeIntervalSince(date) < maxAge else { return nil }
        return try? Data(contentsOf: file)
    }

    static func write(_ profile: String, _ name: String, _ data: Data) {
        let dir = folder(profile)
        try? FileManager.default.createDirectory(at: dir, withIntermediateDirectories: true)
        try? data.write(to: dir.appendingPathComponent(name), options: [.atomic, .completeFileProtectionUntilFirstUserAuthentication])
    }

    static func clear(_ profile: String) { try? FileManager.default.removeItem(at: folder(profile)) }
}
