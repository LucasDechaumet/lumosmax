import SwiftUI
import AVFoundation

private let soundAt = 0.35, hit = soundAt + 0.95 // l'éclat du sort dans intro.m4a
private let introLength = hit + 1.9

/// La baguette sort de l'ombre, un geste, « Lumos Maxima » : la pointe s'embrase et révèle le nom.
struct IntroScreen: View {
    @Environment(Repository.self) private var repo
    @Environment(Navigator.self) private var nav
    @Environment(\.accessibilityReduceMotion) private var still
    @State private var start = Date.now
    @State private var floodAt: Date?
    @State private var skipped = false
    @State private var sound: AVAudioPlayer?

    var body: some View {
        TimelineView(.animation) { tl in
            Canvas { c, size in
                let flood = floodAt.map { min(1, max(0, tl.date.timeIntervalSince($0) / (skipped ? 0.35 : 0.85))) } ?? 0
                LumosScene.draw(c, size, tl.date.timeIntervalSince(start), flood)
            }
        }
        .background(.black).ignoresSafeArea().statusBarHidden()
        .contentShape(.rect).onTapGesture { if floodAt == nil { skipped = true; floodAt = .now; sound?.setVolume(0, fadeDuration: 0.5) } }
        .accessibilityLabel("Lumos Max").accessibilityHint("Touchez pour passer")
        .task {
            // Le dernier compte utilisé se charge déjà pendant l'animation.
            if let p = repo.prefs.active { repo.preload(p) }
            if !repo.prefs.intro || still { leave(); return }
            start = .now
            if repo.prefs.introSound, let url = Bundle.main.url(forResource: "intro", withExtension: "m4a") {
                sound = try? AVAudioPlayer(contentsOf: url)
                try? AVAudioSession.sharedInstance().setCategory(.ambient) // l'animation, elle, respecte le mode silencieux
                sound?.play(atTime: (sound?.deviceCurrentTime ?? 0) + soundAt)
            }
            while Date.now.timeIntervalSince(start) < introLength, floodAt == nil { try? await Task.sleep(for: .milliseconds(30)) }
            if floodAt == nil { floodAt = .now }
            try? await Task.sleep(for: .seconds(skipped ? 0.35 : 0.85))
            leave()
        }
    }

    private func leave() {
        try? AVAudioSession.sharedInstance().setCategory(.playback, mode: .moviePlayback)
        nav.go(repo.prefs.profiles.isEmpty ? .login : .profiles)
    }
}

/// Toute l'animation est dessinée à partir du temps écoulé.
enum LumosScene {
    private static let rays = starPath(150, 84, 9)
    private static let light = Color(hex: 0xE9EBFF)
    private static let wand = Path { p in
        p.addLines([.init(x: -2, y: 0), .init(x: 2, y: 0), .init(x: 6.5, y: 272), .init(x: -6.5, y: 272)]); p.closeSubpath()
        p.addRoundedRect(in: CGRect(x: -10, y: 273, width: 20, height: 8), cornerSize: CGSize(width: 3, height: 3))
        p.move(to: .init(x: -9, y: 284)); p.addLine(to: .init(x: 9, y: 284))
        func q(_ cx: Double, _ cy: Double, _ x: Double, _ y: Double) { p.addQuadCurve(to: .init(x: x, y: y), control: .init(x: cx, y: cy)) }
        q(15, 288, 15, 300); q(14, 310, 11, 318); p.addLine(to: .init(x: 13, y: 398)); q(16, 404, 16, 412); q(16, 427, 0, 427)
        q(-16, 427, -16, 412); q(-16, 404, -13, 398); p.addLine(to: .init(x: -11, y: 318)); q(-14, 310, -15, 300); q(-15, 288, -9, 284)
        p.closeSubpath()
    }

    private static func ramp(_ t: Double, _ a: Double, _ b: Double) -> Double { min(1, max(0, (t - a) / (b - a))) }
    private static func ease(_ x: Double) -> Double { x < 0.5 ? 4 * x * x * x : 1 - pow(-2 * x + 2, 3) / 2 }
    private static func grey(_ v: Double) -> Color { let g = min(1, max(0, v)); return Color(red: g, green: g, blue: min(1, g * 1.06)) }
    private static func disc(_ p: CGPoint, _ r: Double) -> Path { Path(ellipseIn: CGRect(x: p.x - r, y: p.y - r, width: 2 * r, height: 2 * r)) }
    private static func glow(_ c: GraphicsContext, _ color: Color, _ p: CGPoint, _ r: Double, _ a: Double) {
        if r <= 0 || a <= 0 { return }
        var c = c; c.opacity = min(1, a)
        c.fill(disc(p, r), with: .radialGradient(Gradient(colors: [color, color.opacity(0.35), .clear]), center: p, startRadius: 0, endRadius: r))
    }

    static func draw(_ c: GraphicsContext, _ size: CGSize, _ t: Double, _ flood: Double) {
        let k = 0.62, orb = 13.0, gap = 30.0
        // L'étoile, la baguette et le nom forment un bloc, centré dans l'écran.
        let name = c.resolve(Text("Lumos Max").font(Outfit.font(46, .light)).foregroundStyle(.white))
        let nameSize = name.measure(in: size), wide = max(size.width, size.height)
        let block = 150 * k + 427 * k + gap + nameSize.height * 0.8
        let foot = CGPoint(x: size.width / 2, y: (size.height - block) / 2 + 577 * k)
        let lit = ramp(t, hit - 0.04, hit + 0.14), gather = ramp(t, soundAt - 0.25, hit)

        // Le geste : la baguette part en arrière, puis fouette vers l'avant au moment du sort.
        let angle = -6 - 14 * ease(ramp(t, 0.1, hit - 0.33)) + 27 * ease(ramp(t, hit - 0.33, hit + 0.02)) - 7 * ease(ramp(t, hit + 0.02, hit + 0.9))
        let rad = angle * .pi / 180
        let tip = CGPoint(x: foot.x + sin(rad) * 427 * k, y: foot.y - cos(rad) * 427 * k)

        if lit > 0 { glow(c, Color(hex: 0x6D74B8), tip, wide * (0.15 + 0.5 * ease(ramp(t, hit, hit + 0.7))), 0.75 * (1 - 0.55 * ramp(t, hit + 0.2, hit + 1.5)) * lit) }

        // Étincelles attirées par la pointe pendant l'incantation.
        if gather > 0, t < hit + 0.06 {
            for i in 0..<16 {
                let phase = (t / 0.7 + Double(i) / 16).truncatingRemainder(dividingBy: 1), a = Double(i) * 2.4 + t / 0.9, r = (1 - phase) * 90
                c.fill(disc(CGPoint(x: tip.x + cos(a) * r, y: tip.y + sin(a) * r), 1.2), with: .color(Lumos.magic.opacity(phase * gather * 0.9)))
            }
        }

        // La baguette, éclairée par sa propre pointe.
        var w = c
        w.translateBy(x: foot.x, y: foot.y); w.rotate(by: .degrees(angle)); w.scaleBy(x: k, y: k); w.translateBy(x: 0, y: -427)
        w.opacity = ramp(t, 0.05, 0.6)
        w.fill(wand, with: .linearGradient(Gradient(colors: [grey(0.22 + 0.4 * gather * gather + 0.78 * lit), grey(0.12 + 0.1 * gather + 0.8 * lit)]), startPoint: .zero, endPoint: CGPoint(x: 0, y: 427)))

        // La pointe : une lueur hésitante, puis l'éclat.
        if gather > 0, lit < 1 {
            let flicker = 0.75 + 0.25 * sin(t * 1000 / 31)
            glow(c, Lumos.magic, tip, 6 + 46 * gather * gather, gather * flicker); glow(c, .white, tip, 2 + 9 * gather * gather, gather * flicker)
        }
        if lit > 0 {
            let pop = 1 + 0.9 * lit * (1 - ease(ramp(t, hit + 0.06, hit + 0.75))), breath = 1 + 0.04 * sin((t - hit) / 0.26)
            glow(c, Lumos.magic, tip, 88 * pop * breath, 0.75 * lit)
            var s = c
            s.translateBy(x: tip.x, y: tip.y); s.rotate(by: .degrees(min(4, max(0, t - hit)) * 4.2)); s.scaleBy(x: k * pop * breath, y: k * pop * breath); s.opacity = lit * 0.9
            s.fill(rays, with: .radialGradient(Gradient(colors: [.white, .white.opacity(0.4), .clear]), center: .zero, startRadius: 0, endRadius: 150))
            glow(c, .white, tip, 34 * pop * breath, lit)
            c.fill(disc(tip, orb * pop), with: .color(.white.opacity(lit)))
        }

        // Poussière de lumière projetée par l'éclat.
        let burst = ramp(t, hit, hit + 1.9)
        if burst > 0, burst < 1 {
            for i in 0..<30 {
                let a = Double(i) * 2.399, reach = Double(110 + i * 53 % 190) * (1 - pow(1 - burst, 3))
                let p = CGPoint(x: tip.x + cos(a) * reach, y: tip.y + sin(a) * reach + 46 * burst * burst)
                c.fill(disc(p, 0.8 + Double(i % 3) * 0.6), with: .color(.white.opacity((1 - burst) * (0.6 + 0.4 * sin(t / 0.06 + Double(i))))))
            }
        }

        // Le nom, révélé par la lumière depuis le centre.
        let reveal = ease(ramp(t, hit + 0.25, hit + 1.35))
        if reveal > 0 {
            let at = CGRect(x: size.width / 2 - nameSize.width / 2, y: foot.y + gap, width: nameSize.width, height: nameSize.height)
            c.drawLayer { l in
                l.draw(name, in: at)
                if reveal < 1 {
                    l.blendMode = .destinationIn
                    l.fill(Path(CGRect(origin: .zero, size: size)), with: .radialGradient(Gradient(stops: [.init(color: .white, location: 0), .init(color: .white, location: 0.6), .init(color: .clear, location: 1)]), center: CGPoint(x: at.midX, y: at.minY), startRadius: 0, endRadius: nameSize.width * 0.95 * reveal))
                }
            }
        }

        // Final : la lumière grandit depuis la pointe jusqu'à remplir tout l'écran.
        if flood > 0 {
            let grow = flood * flood * (3 - 2 * flood), reach = 13 + wide * 1.6 * grow * grow, solid = min(0.999, 0.35 + 0.65 * grow)
            c.fill(disc(tip, reach), with: .radialGradient(Gradient(stops: [.init(color: light, location: 0), .init(color: light, location: solid), .init(color: light.opacity(0), location: 1)]), center: tip, startRadius: 0, endRadius: reach))
            c.fill(Path(CGRect(origin: .zero, size: size)), with: .color(light.opacity(ramp(flood, 0.75, 1))))
        }

        // Un voile clair, le temps de l'éclat.
        let flash = t < hit ? ramp(t, hit - 0.07, hit) : 1 - ramp(t, hit, hit + 0.6)
        if flash > 0 {
            var f = c; f.opacity = 0.6 * flash * flash
            f.fill(Path(CGRect(origin: .zero, size: size)), with: .radialGradient(Gradient(colors: [Color(hex: 0xF1F2FF), Color(hex: 0x8B90D8), Color(hex: 0x23264A)]), center: tip, startRadius: 0, endRadius: wide * 0.75))
        }
    }
}

/// Ouverture d'un profil, avec les solutions utiles si le serveur ne répond pas.
struct LoadingScreen: View {
    let profile: Profile, refresh: Bool, session: Int
    @Environment(Repository.self) private var repo
    @Environment(Navigator.self) private var nav
    @State private var attempt = 0
    @State private var pulse = false

    var body: some View {
        ZStack(alignment: .bottom) {
            TimelineView(.animation(minimumInterval: 1 / 30)) { tl in Canvas { c, size in LumosScene.draw(c, size, 100 + tl.date.timeIntervalSinceReferenceDate.truncatingRemainder(dividingBy: 600), 0) } }.ignoresSafeArea()
            if case let .error(message) = repo.state {
                VStack(spacing: 10) {
                    Text(message).font(.bodyLarge).foregroundStyle(Lumos.secondary).multilineTextAlignment(.center).padding(.bottom, 6)
                    Pill("Réessayer", prominent: true, wide: true) { repo.clearError(); attempt += 1 }
                    Pill("Changer de profil", wide: true) { repo.clearError(); nav.go(.profiles) }
                    Pill("Ajouter un compte", wide: true) { repo.clearError(); nav.addingAccount = true }
                }
                .padding(24).frame(maxWidth: 420).glassPanel().padding(20)
            } else if case let .loading(step) = repo.state {
                Text(step).font(.bodyMedium).foregroundStyle(Lumos.secondary).opacity(pulse ? 1 : 0.4)
                    .animation(.easeInOut(duration: 0.9).repeatForever(), value: pulse).onAppear { pulse = true }.padding(.bottom, 40)
            }
        }
        .background(.black)
        .task(id: attempt) { 
            // Un chargement plus court que le fondu fait relancer cette tâche alors que l'écran s'en va déjà.
            guard nav.session == session else { return }
            if await repo.open(profile, refresh: refresh), nav.session == session { nav.go(.home) }
        }
    }
}
