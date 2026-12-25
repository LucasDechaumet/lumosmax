import SwiftUI
import Observation

struct Track: Identifiable, Hashable {
    let id: Int, language: String?, label: String, impaired: Bool, forced: Bool, isImage: Bool, selected: Bool
}

enum Aspect: CaseIterable {
    case fit, zoom, stretch
    var label: String { switch self { case .fit: "Adapter"; case .zoom: "Zoom"; case .stretch: "Étirer" } }
}

/// Lecture, pistes audio et sous-titres, reconnexion automatique du direct.
@MainActor @Observable
final class PlayerModel {
    private(set) var position = 0.0
    private(set) var duration = 0.0
    private(set) var paused = false
    private(set) var buffering = true
    private(set) var error: String?
    private(set) var audio: [Track] = []
    private(set) var texts: [Track] = []
    /// Pistes de sous-titres affichées, dans l'ordre : la première en grand, la seconde en petit.
    private(set) var chosen: [Track] = []
    /// Des sous-titres en images (Blu-ray, DVB) sont affichés : c'est mpv qui les dessine.
    var imageCues: Bool { chosen.contains(where: \.isImage) }
    var aspect = Aspect.fit { didSet { applyAspect() } }
    var muted = false { didSet { mpv.set("mute", muted ? "yes" : "no") } }
    /// Faux pour une vignette : aucun sous-titre.
    var wantsSubtitles = false { didSet { if wantsSubtitles != oldValue { applyText() } } }

    @ObservationIgnored let view: VideoView
    @ObservationIgnored var onEnded: (() -> Void)?
    /// Appelé quand le débit ne suit pas (coupures répétées).
    @ObservationIgnored var onWeakNetwork: (() -> Void)?

    @ObservationIgnored private let mpv: Mpv
    @ObservationIgnored private let languages: () -> [String]
    private var primaryText = ""
    private var secondaryText = ""
    private var forced: Track?
    @ObservationIgnored private var userText: [Int]?
    @ObservationIgnored private var current: Playable?
    @ObservationIgnored private var retries = 0
    @ObservationIgnored private var started = false
    @ObservationIgnored private var stopped = true
    @ObservationIgnored private var recovery: Task<Void, Never>?
    @ObservationIgnored private var stallWatch: Task<Void, Never>?
    @ObservationIgnored private var stalls: [Date] = []
    /// La vidéo a déjà montré une image : une coupure mérite alors plus de patience.
    @ObservationIgnored private var played = false
    @ObservationIgnored private var lastLog = ""
    @ObservationIgnored private var seekingUntil = Date.distantPast
    @ObservationIgnored private var sentText = ["no", "no", "no"]

    init(light: Bool = false, audioLanguage: String = "", languages: @escaping () -> [String] = { [] }) {
        self.languages = languages
        view = VideoView(light: light)
        mpv = Mpv(view: view, light: light, audioLanguage: audioLanguage)
        mpv.onEvent = { [weak self] in self?.handle($0) }
    }

    // Lecture

    func play(_ item: Playable, from start: Double = 0) {
        recovery?.cancel(); stallWatch?.cancel()
        if item.url != current?.url { stalls = []; userText = nil; texts = []; audio = []; chosen = []; forced = nil; duration = 0; played = false }
        current = item; retries = 0; started = false; stopped = false
        error = nil; buffering = true; position = start; primaryText = ""; secondaryText = ""; lastLog = ""
        mpv.set("pause", "no")
        mpv.set("secondary-sid", "no"); mpv.set("sid", "no"); sentText = ["no", "no", "no"]
        mpv.command("loadfile", item.url, "replace", "-1", "start=\(start > 0 ? String(format: "%.2f", start) : "none")")
    }

    func pause() { if !stopped { mpv.set("pause", "yes") } }
    func togglePlay() { if !stopped { mpv.set("pause", paused ? "no" : "yes") } }

    func seek(to seconds: Double) {
        let target = max(0, duration > 0 ? min(seconds, duration - 1) : seconds)
        started = false // la mise en mémoire qui suit n'est pas une coupure
        position = target; seekingUntil = .now + 1.5
        mpv.command("seek", String(format: "%.2f", target), "absolute")
    }
    func seek(by delta: Double) { seek(to: position + delta) }

    /// Ferme la connexion au serveur (beaucoup d'abonnements limitent les lectures simultanées).
    func stop() { recovery?.cancel(); stallWatch?.cancel(); stopped = true; mpv.command("stop") }
    /// Reprend au même endroit ; le direct repart du présent.
    func resume() { if let current { play(current, from: current.isLive ? 0 : position) } }
    func close() { stop(); mpv.close() }

    private func applyAspect() {
        mpv.set("keepaspect", aspect == .stretch ? "no" : "yes")
        mpv.set("panscan", aspect == .zoom ? "1" : "0")
    }

    // Nouvelles du moteur

    private func handle(_ e: Mpv.Event) {
        if stopped { return }
        switch e {
        case .time(let t): if Date.now > seekingUntil { position = t }
        case .duration(let d): duration = current?.isLive == true ? 0 : d
        case .paused(let p): paused = p
        case .waiting(let w):
            buffering = w || !started
            stallWatch?.cancel()
            if w, started { stalled() }
        case .restarted: started = true; played = true; seekingUntil = .distantPast; buffering = false; retries = 0; error = nil
        case .loaded, .tracks: Task { await refreshTracks() }
        case .first(let s): primaryText = clean(s)
        case .second(let s): secondaryText = clean(s)
        case .log(let s): lastLog += s.lowercased(); lastLog = String(lastLog.suffix(1500))
        case .ended(let failed): ended(failed)
        }
    }

    private func clean(_ s: String) -> String { s.split(whereSeparator: \.isWhitespace).joined(separator: " ") }

    private func ended(_ failed: Bool) {
        guard let item = current else { return }
        if !failed, !item.isLive {
            // Un serveur qui coupe en plein film se présente aussi comme une fin : on reprend alors au même endroit.
            if duration > 0, position < duration * 0.97 - 5, retries < 8 { reconnect(); return }
            onEnded?(); return
        }
        let refused = lastLog.range(of: #"http error (4\d\d)"#, options: .regularExpression) != nil
        if refused { fail("Le serveur a refusé le flux (connexions simultanées dépassées ou abonnement expiré)."); return }
        if retries < (played ? 8 : item.isLive ? 3 : 1) { reconnect(); return }
        fail(item.isLive ? "Cette chaîne ne répond pas. Le nombre de connexions est peut-être dépassé ; sinon, essayez l'autre format de chaînes dans Réglages." : "Connexion au flux impossible.")
    }

    private func fail(_ message: String) { error = message; buffering = false }

    /// Relance après une coupure, en laissant de plus en plus de temps à la connexion pour revenir.
    private func reconnect() {
        guard let item = current else { return }
        let attempt = retries + 1, from = item.isLive ? 0 : position
        buffering = true; recovery?.cancel()
        recovery = Task {
            try? await Task.sleep(for: .milliseconds(min(500 * attempt * attempt, 6000)))
            if Task.isCancelled { return }
            play(item, from: from); retries = attempt
        }
    }

    private func stalled() {
        stalls.append(.now); stalls.removeAll { Date.now.timeIntervalSince($0) > 120 }
        if stalls.count >= 3 { stalls = []; onWeakNetwork?(); return }
        stallWatch = Task { try? await Task.sleep(for: .seconds(12)); if !Task.isCancelled { stalls = []; onWeakNetwork?() } }
    }

    // Pistes

    private func refreshTracks() async {
        let raw = await mpv.tracks()
        func flag(_ o: JSON, _ k: String) -> Bool { (o[k] as? NSNumber)?.boolValue ?? false }
        func has(_ o: JSON, _ p: String) -> Bool { o.s("title").range(of: p, options: [.regularExpression, .caseInsensitive]) != nil }
        func options(_ type: String) -> [Track] {
            let found = raw.filter { $0.s("type") == type }.map { o -> (Track, String?) in
                let impaired = flag(o, "hearing-impaired") || has(o, #"hearing|\bsdh\b|\bcc\b|malentendant|sourd"#)
                var parts = [Languages.name(o.opt("lang")) ?? o.opt("title") ?? "Piste"]
                if type == "audio" {
                    if flag(o, "visual-impaired") || has(o, "descri") { parts.append("audiodescription") }
                    if has(o, "comment") { parts.append("commentaires") }
                    if (o.int("demux-channel-count") ?? 0) >= 6 { parts.append("5.1") }
                } else if impaired { parts.append("malentendants") }
                let image = ["hdmv_pgs_subtitle", "dvd_subtitle", "dvb_subtitle", "xsub"].contains(o.s("codec"))
                return (Track(id: o.int("id") ?? 0, language: o.opt("lang"), label: parts.joined(separator: " · "), impaired: impaired,
                              forced: flag(o, "forced") || has(o, "forced|forc[ée]|foreign"), isImage: image, selected: flag(o, "selected")), o.opt("title"))
            }
            // Deux pistes au même nom : on ajoute l'intitulé du fichier pour les distinguer.
            let count = Dictionary(grouping: found, by: \.0.label).mapValues(\.count)
            return found.map { t, title in
                guard count[t.label]! > 1, let title, title != t.label else { return t }
                return Track(id: t.id, language: t.language, label: "\(t.label) · \(title)", impaired: t.impaired, forced: t.forced, isImage: t.isImage, selected: t.selected)
            }
        }
        audio = options("audio")
        let all = options("sub")
        texts = all.filter { !$0.forced }
        // Piste « forced » dans la langue écoutée : les rares passages en langue étrangère sont alors traduits.
        let heard = Languages.normalize(audio.first(where: \.selected)?.language)
        forced = heard == nil ? nil : all.first { $0.forced && Languages.normalize($0.language) == heard }
        applyText()
    }

    func selectAudio(_ t: Track) { mpv.set("aid", "\(t.id)") }

    /// Ajoute ou retire une piste. Deux au plus : une troisième prend la place de la seconde.
    func toggleText(_ t: Track) {
        if chosen.contains(where: { $0.id == t.id }) { userText = chosen.filter { $0.id != t.id }.map(\.id) }
        else {
            // Deux pistes en images se dessineraient au même endroit.
            let kept = chosen.prefix(1).filter { !($0.isImage && t.isImage) }
            userText = kept.map(\.id) + [t.id]
        }
        applyText()
    }
    func clearText() { userText = []; applyText() }

    /// Les pistes de l'utilisateur, sinon celles dans ses langues, sinon une piste dont la langue n'est pas indiquée.
    private func pick() -> [Track] {
        guard wantsSubtitles else { return [] }
        if let userText { return userText.compactMap { id in texts.first { $0.id == id } } }
        let wanted = languages()
        if wanted.isEmpty { return [] }
        let found = wanted.compactMap { l in texts.filter { Languages.normalize($0.language) == l }.min { !$0.impaired && $1.impaired } }
        if found.isEmpty { return Array(texts.filter { Languages.normalize($0.language) == nil }.prefix(1)) }
        return found.filter(\.isImage).count > 1 ? Array(found.prefix(1)) : found
    }

    private func applyText() {
        chosen = pick()
        // mpv lit deux pistes ; celle en images doit être la principale, la seule qu'il dessine lui-même.
        let main = chosen.first(where: \.isImage) ?? chosen.first ?? (wantsSubtitles ? forced : nil)
        let other = chosen.first { $0.id != main?.id }
        let wish = [main.map { "\($0.id)" } ?? "no", other.map { "\($0.id)" } ?? "no", main?.isImage == true ? "yes" : "no"]
        // Choisir une piste modifie la liste des pistes, ce qui nous ramène ici : rien n'est renvoyé sans changement.
        if wish == sentText { return }
        sentText = wish; primaryText = ""; secondaryText = ""
        mpv.set("secondary-sid", "no")
        mpv.set("sid", wish[0]); mpv.set("secondary-sid", wish[1]); mpv.set("sub-visibility", wish[2])
    }

    /// Texte à l'écran : la première langue en grand, la seconde en petit.
    var lines: (first: String?, second: String?) {
        func filled(_ s: String) -> String? { s.isEmpty ? nil : s }
        if chosen.isEmpty { return (forced?.isImage == false && wantsSubtitles ? filled(primaryText) : nil, nil) }
        if chosen[0].isImage { return (nil, filled(secondaryText)) }
        if chosen.count > 1, chosen[1].isImage { return (filled(secondaryText), nil) }
        return (filled(primaryText), chosen.count > 1 ? filled(secondaryText) : nil)
    }
}

/// L'image de la vidéo dans l'interface.
struct VideoSurface: UIViewRepresentable {
    let model: PlayerModel
    var fills = false
    func makeUIView(context: Context) -> UIView {
        let box = UIView(); box.backgroundColor = .black; box.isUserInteractionEnabled = false; box.clipsToBounds = true
        attach(box); return box
    }
    func updateUIView(_ box: UIView, context: Context) { if model.view.superview !== box { attach(box) }; model.view.fills = fills }
    private func attach(_ box: UIView) {
        model.view.frame = box.bounds; model.view.autoresizingMask = [.flexibleWidth, .flexibleHeight]; box.addSubview(model.view)
    }
}
