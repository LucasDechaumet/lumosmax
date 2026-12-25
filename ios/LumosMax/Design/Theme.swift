import SwiftUI
import CoreText

/// Même langage visuel que l'app TV : noir, halo coloré, verre dépoli.
enum Lumos {
    static let elevated = Color(hex: 0x161618), tile = Color(hex: 0x1C1C1E), tilePressed = Color(hex: 0x3A3A3F)
    static let panel = Color(hex: 0x1A1A1D).opacity(0.98)
    static let hairline = Color.white.opacity(0.15), border = Color.white.opacity(0.22)
    static let glass = Color.white.opacity(0.12), glassStrong = Color.white.opacity(0.24)
    static let primary = Color.white, secondary = Color.white.opacity(0.7), tertiary = Color.white.opacity(0.45)
    static let focus = Color(hex: 0xF5F5F7), onFocus = Color(hex: 0x111111)
    static let live = Color(hex: 0xFF453A), magic = Color(hex: 0xC3C9FF), glow = Color(hex: 0x3A3D4A)
    static let secondSubtitle = Color(hex: 0xFFE9A8)
    /// Marge latérale commune à tous les écrans.
    static let edge: CGFloat = 20
}

extension Color {
    init(hex: UInt32) { self.init(red: Double(hex >> 16 & 255) / 255, green: Double(hex >> 8 & 255) / 255, blue: Double(hex & 255) / 255) }
}

/// Outfit est une police variable : la graisse se règle sur l'axe « wght ».
enum Outfit {
    enum Weight: Int { case light = 300, regular = 400, medium = 500, semibold = 600 }
    private static var cache: [String: Font] = [:]
    private static let name: String = {
        guard let url = Bundle.main.url(forResource: "Outfit", withExtension: "ttf"), let p = CGDataProvider(url: url as CFURL), let f = CGFont(p), let n = f.postScriptName else { return "Outfit" }
        return n as String
    }()

    static func font(_ size: CGFloat, _ weight: Weight = .regular) -> Font {
        let key = "\(size)/\(weight.rawValue)"
        if let f = cache[key] { return f }
        let axis = 0x77676874 // « wght »
        let d = UIFontDescriptor(fontAttributes: [.name: name, UIFontDescriptor.AttributeName(rawValue: kCTFontVariationAttribute as String): [axis: weight.rawValue]])
        let f = Font(UIFont(descriptor: d, size: size))
        cache[key] = f
        return f
    }
}

extension Font {
    static let displayLarge = Outfit.font(38, .light), displayMedium = Outfit.font(32, .light), displaySmall = Outfit.font(27, .light)
    static let headlineLarge = Outfit.font(25, .light), headlineMedium = Outfit.font(21), headlineSmall = Outfit.font(19)
    static let titleLarge = Outfit.font(18), titleMedium = Outfit.font(16), titleSmall = Outfit.font(14, .medium)
    static let bodyLarge = Outfit.font(16), bodyMedium = Outfit.font(14), bodySmall = Outfit.font(12.5)
    static let labelLarge = Outfit.font(14, .medium), labelMedium = Outfit.font(12, .medium), labelSmall = Outfit.font(11, .medium)
}
