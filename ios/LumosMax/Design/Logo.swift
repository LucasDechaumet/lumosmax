import SwiftUI

/// Étoile à huit branches centrée sur l'origine : quatre longues, quatre courtes.
func starPath(_ long: CGFloat, _ short: CGFloat, _ inner: CGFloat) -> Path {
    var points: [CGPoint] = []
    for i in 0..<16 {
        let r: CGFloat = i % 2 == 1 ? inner : i % 4 == 0 ? long : short
        let a: CGFloat = (CGFloat(i) * 22.5 - 90) * .pi / 180
        points.append(CGPoint(x: r * cos(a), y: r * sin(a)))
    }
    var p = Path()
    p.addLines(points)
    p.closeSubpath()
    return p
}

/// Le logo : une baguette dont la pointe s'illumine. Même dessin que l'app TV, dans un carré de 100.
enum LumosLogo {
    private static let wand = Path { p in
        p.addLines([.init(x: -1.3, y: 0), .init(x: 1.3, y: 0), .init(x: 2.8, y: 45), .init(x: -2.8, y: 45)]); p.closeSubpath()
        p.addRect(CGRect(x: -4.2, y: 46.2, width: 8.4, height: 3.4))
        p.move(to: .init(x: -3.6, y: 51)); p.addLine(to: .init(x: 3.6, y: 51))
        p.addQuadCurve(to: .init(x: 5.6, y: 56), control: .init(x: 5.6, y: 53)); p.addQuadCurve(to: .init(x: 4.4, y: 60), control: .init(x: 5.2, y: 58))
        p.addLine(to: .init(x: 5, y: 70)); p.addQuadCurve(to: .init(x: 6, y: 74), control: .init(x: 6, y: 72)); p.addQuadCurve(to: .init(x: 0, y: 78.5), control: .init(x: 6, y: 78.5))
        p.addQuadCurve(to: .init(x: -6, y: 74), control: .init(x: -6, y: 78.5)); p.addQuadCurve(to: .init(x: -5, y: 70), control: .init(x: -6, y: 72))
        p.addLine(to: .init(x: -4.4, y: 60)); p.addQuadCurve(to: .init(x: -5.6, y: 56), control: .init(x: -5.2, y: 58)); p.addQuadCurve(to: .init(x: -3.6, y: 51), control: .init(x: -5.6, y: 53))
        p.closeSubpath()
    }
    private static let star = starPath(29, 18, 5.5)

    static func draw(_ base: GraphicsContext, size: CGFloat) {
        var c = base
        c.scaleBy(x: size / 100, y: size / 100); c.translateBy(x: 67, y: 32)
        c.fill(Path(ellipseIn: CGRect(x: -32, y: -32, width: 64, height: 64)), with: .radialGradient(Gradient(colors: [Lumos.magic.opacity(0.8), .clear]), center: .zero, startRadius: 0, endRadius: 32))
        c.fill(star, with: .color(.white))
        c.fill(Path(ellipseIn: CGRect(x: -9, y: -9, width: 18, height: 18)), with: .color(.white))
        c.rotate(by: .degrees(40))
        c.fill(wand, with: .color(.white))
    }
}

struct Logo: View {
    var size: CGFloat = 56
    var body: some View {
        HStack(spacing: size * 0.18) {
            Canvas { c, _ in LumosLogo.draw(c, size: size) }.frame(width: size, height: size)
            Text("Lumos Max").font(Outfit.font(size * 0.58, .light))
        }
        .accessibilityElement(children: .ignore).accessibilityLabel("Lumos Max")
    }
}

