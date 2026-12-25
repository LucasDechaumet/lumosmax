import SwiftUI
import ImageIO

/// Images réduites à la taille affichée, gardées en mémoire et sur l'appareil.
final class ImageStore: @unchecked Sendable {
    static let shared = ImageStore()
    private let memory = NSCache<NSString, UIImage>()
    private let session: URLSession
    private var running: [String: Task<UIImage?, Never>] = [:]
    private let lock = NSLock()

    init() {
        memory.totalCostLimit = 90 << 20
        let c = URLSessionConfiguration.default
        c.urlCache = URLCache(memoryCapacity: 8 << 20, diskCapacity: 250 << 20)
        c.requestCachePolicy = .returnCacheDataElseLoad
        c.httpMaximumConnectionsPerHost = 8
        c.timeoutIntervalForRequest = 20
        session = URLSession(configuration: c)
    }

    private func key(_ url: String, _ side: Int) -> String { "\(side)|\(url)" }
    func cached(_ url: String, _ side: Int) -> UIImage? { memory.object(forKey: key(url, side) as NSString) }

    func load(_ url: String, _ side: Int) async -> UIImage? {
        if let i = cached(url, side) { return i }
        let k = key(url, side)
        let task: Task<UIImage?, Never> = lock.withLock {
            if let t = running[k] { return t }
            let t = Task.detached(priority: .utility) { [self] () -> UIImage? in
                defer { lock.withLock { running[k] = nil } }
                guard let u = URL(string: url) ?? url.addingPercentEncoding(withAllowedCharacters: .urlQueryAllowed).flatMap(URL.init(string:)),
                      let (data, _) = try? await session.data(from: u),
                      let src = CGImageSourceCreateWithData(data as CFData, [kCGImageSourceShouldCache: false] as CFDictionary),
                      let cg = CGImageSourceCreateThumbnailAtIndex(src, 0, [
                        kCGImageSourceCreateThumbnailFromImageAlways: true, kCGImageSourceShouldCacheImmediately: true,
                        kCGImageSourceCreateThumbnailWithTransform: true, kCGImageSourceThumbnailMaxPixelSize: side,
                      ] as CFDictionary) else { return nil }
                let image = UIImage(cgImage: cg)
                memory.setObject(image, forKey: k as NSString, cost: cg.bytesPerRow * cg.height)
                return image
            }
            running[k] = t
            return t
        }
        return await task.value
    }
}

struct RemoteImage<Placeholder: View>: View {
    let url: String?
    var side = 480
    var mode = ContentMode.fill
    @ViewBuilder var placeholder: () -> Placeholder
    @State private var image: UIImage?

    var body: some View {
        ZStack {
            if let shown = image ?? url.flatMap({ ImageStore.shared.cached($0, side) }) {
                Image(uiImage: shown).resizable().aspectRatio(contentMode: mode).transition(.opacity)
            } else { placeholder() }
        }
        .task(id: url) {
            guard let url, !url.isEmpty else { image = nil; return }
            if let kept = ImageStore.shared.cached(url, side) { image = kept; return }
            image = nil
            let loaded = await ImageStore.shared.load(url, side)
            if !Task.isCancelled { withAnimation(.easeOut(duration: 0.2)) { image = loaded } }
        }
    }
}

/// Teinte dominante d'une image, assez sombre pour rester lisible derrière du texte blanc.
enum ArtColor {
    @MainActor private static var cache: [String: Color] = [:]

    @MainActor static func of(_ url: String?) async -> Color {
        guard let url, !url.isEmpty else { return Lumos.glow }
        if let c = cache[url] { return c }
        guard let image = await ImageStore.shared.load(url, 48)?.cgImage else { return Lumos.glow }
        let color = await Task.detached { dominant(image) }.value
        cache[url] = color
        return color
    }

    private static func dominant(_ image: CGImage) -> Color {
        let w = image.width, h = image.height
        var px = [UInt8](repeating: 0, count: w * h * 4)
        guard let c = CGContext(data: &px, width: w, height: h, bitsPerComponent: 8, bytesPerRow: w * 4, space: CGColorSpaceCreateDeviceRGB(), bitmapInfo: CGImageAlphaInfo.premultipliedLast.rawValue) else { return Lumos.glow }
        c.draw(image, in: CGRect(x: 0, y: 0, width: w, height: h))
        var r = 0.0, g = 0.0, b = 0.0, total = 0.0
        for i in stride(from: 0, to: px.count, by: 4) where px[i + 3] >= 128 {
            let x = Double(px[i]) / 255, y = Double(px[i + 1]) / 255, z = Double(px[i + 2]) / 255
            let weight = max(x, y, z) - min(x, y, z) // saturation × luminosité
            if weight < 0.12 { continue }
            r += x * weight; g += y * weight; b += z * weight; total += weight
        }
        guard total > Double(w * h) * 0.01 else { return Lumos.glow }
        var hue: CGFloat = 0, sat: CGFloat = 0, bri: CGFloat = 0, a: CGFloat = 0
        UIColor(red: r / total, green: g / total, blue: b / total, alpha: 1).getHue(&hue, saturation: &sat, brightness: &bri, alpha: &a)
        return Color(hue: hue, saturation: min(sat, 0.7), brightness: 0.42)
    }
}

/// Fond noir avec un halo discret, teinté par l'image mise en avant.
struct Ambient: View {
    var artwork: String?
    @State private var color = Lumos.glow
    var body: some View {
        GeometryReader { g in
            let r = max(g.size.width, g.size.height) * 0.62
            RadialGradient(colors: [color.opacity(0.62), color.opacity(0.2), .clear], center: UnitPoint(x: 0.25, y: 0.12), startRadius: 0, endRadius: r)
        }
        .background(.black)
        .ignoresSafeArea()
        .task(id: artwork) { let c = await ArtColor.of(artwork); withAnimation(.easeInOut(duration: 0.7)) { color = c } }
    }
}
