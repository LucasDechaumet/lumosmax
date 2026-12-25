import SwiftUI
import Observation

enum SidePanel { case none, subtitles, audio }

@MainActor @Observable
final class ControlsState {
    var overlay = true
    var panel = SidePanel.none
    /// Position visée pendant que le doigt glisse sur la barre.
    var scrub: Double?
    /// Change à chaque geste : les commandes se cachent après un moment sans rien toucher.
    private(set) var touches = 0
    func touch() { touches += 1 }
    func toggle() { withAnimation(.easeInOut(duration: 0.22)) { if panel != .none { panel = .none } else { overlay.toggle() } }; touch() }
    func show(_ p: SidePanel) { withAnimation(.easeInOut(duration: 0.25)) { panel = p }; touch() }
}

struct SubtitleText: View {
    let first: String?, second: String?, size: Int, background: Bool
    private var base: CGFloat { [17, 21, 26][min(2, max(0, size))] }

    var body: some View {
        if first != nil || second != nil {
            VStack(spacing: 3) {
                if let first { line(first, base, .white) }
                if let second { line(second, base * 0.72, Lumos.secondSubtitle) }
            }
            .multilineTextAlignment(.center)
            .padding(.horizontal, background ? 14 : 0).padding(.vertical, background ? 6 : 0)
            .background { if background { RoundedRectangle(cornerRadius: 12).fill(.black.opacity(0.45)) } }
        }
    }
    private func line(_ s: String, _ size: CGFloat, _ color: Color) -> some View {
        Text(s).font(Outfit.font(size, .medium)).foregroundStyle(color).shadow(color: .black, radius: 3).shadow(color: .black.opacity(0.7), radius: 1).fixedSize(horizontal: false, vertical: true)
    }
}

/// Sous-titres, commandes et panneaux : communs au lecteur et au multi-écran.
struct PlayerControls: View {
    let ui: ControlsState, model: PlayerModel, item: Playable
    let onClose: () -> Void
    var onNext: (() -> Void)?
    var onMulti: (() -> Void)?
    /// Direct : chaîne suivante (+1) ou précédente (−1).
    var onZap: ((Int) -> Void)?
    var subtitleRect: CGRect?
    @Environment(Repository.self) private var repo
    @State private var epg: [Programme] = []

    var body: some View {
        @Bindable var ui = ui
        ZStack {
            if ui.overlay, ui.panel == .none {
                LinearGradient(stops: [.init(color: .black.opacity(0.75), location: 0), .init(color: .black.opacity(0.2), location: 0.35), .init(color: .black.opacity(0.3), location: 0.55), .init(color: .black.opacity(0.88), location: 1)], startPoint: .top, endPoint: .bottom)
                    .ignoresSafeArea().allowsHitTesting(false).transition(.opacity)
            }
            subtitles // au-dessus du voile sombre : ils gardent leur éclat
            if ui.overlay, ui.panel == .none { overlay.transition(.opacity) }
            if ui.panel != .none { panel.transition(.move(edge: .trailing).combined(with: .opacity)) }
        }
        .foregroundStyle(.white)
        .onAppear { model.wantsSubtitles = true }
        .task(id: item) { epg = []; if item.isLive, let ch = repo.library.channels.first(where: { $0.id == item.channelId }) { epg = await repo.epg(ch) } }
        .task(id: "\(ui.touches)|\(ui.overlay)|\(ui.panel)|\(model.paused)|\(ui.scrub == nil)") {
            guard ui.overlay, ui.panel == .none, !model.paused, ui.scrub == nil, !UIAccessibility.isVoiceOverRunning else { return }
            try? await Task.sleep(for: .seconds(4))
            if !Task.isCancelled { withAnimation(.easeInOut(duration: 0.3)) { ui.overlay = false } }
        }
    }

    // Sous-titres

    private var subtitles: some View {
        let lines = model.lines, top = model.imageCues, raised = ui.overlay && ui.panel == .none
        return GeometryReader { g in
            let r = subtitleRect ?? CGRect(origin: .zero, size: g.size)
            SubtitleText(first: lines.first, second: lines.second, size: repo.prefs.subtitleSize, background: repo.prefs.subtitleBackground)
                .padding(.horizontal, 60).padding(.trailing, ui.panel == .none ? 0 : 300)
                .padding(.top, top ? 24 : 0).padding(.bottom, raised ? max(24, 142 - (g.size.height - r.maxY)) : 24)
                // Des sous-titres en images occupent déjà le bas : l'autre langue passe en haut.
                .frame(width: r.width, height: r.height, alignment: top ? .top : .bottom)
                .offset(x: r.minX, y: r.minY)
        }
        .ignoresSafeArea().allowsHitTesting(false)
        .animation(.easeInOut(duration: 0.2), value: raised)
    }

    // Commandes

    private var overlay: some View {
        VStack(spacing: 0) {
            HStack(alignment: .top, spacing: 14) {
                round("chevron.left", "Fermer", size: 42, action: onClose)
                if item.isLive { ChannelLogo(url: item.logo, size: 42) }
                VStack(alignment: .leading, spacing: 2) {
                    if item.isLive { LiveBadge() }
                    Text(item.title).font(.headlineMedium).lineLimit(1)
                    if !item.isLive, let s = item.subtitle { Text(s).font(.bodyMedium).foregroundStyle(Lumos.secondary).lineLimit(1) }
                }
                .frame(minHeight: 42)
                Spacer()
                TimelineView(.everyMinute) { Text(clock($0.date)).font(.titleLarge).foregroundStyle(Lumos.secondary) }.padding(.top, 9)
            }
            Spacer()
            center
            Spacer()
            if item.isLive { if model.error == nil { ProgrammeLines(epg: epg).frame(maxWidth: .infinity, alignment: .leading).padding(.bottom, 14) } } else { SeekBar(ui: ui, model: model).padding(.bottom, 8) }
            pills
        }
        .padding(.horizontal, 12).padding(.vertical, 14)
    }

    @ViewBuilder private var center: some View {
        if model.error == nil {
            HStack(spacing: 44) {
                if item.isLive { if let onZap { round("chevron.down", "Chaîne précédente", size: 50) { onZap(-1) } } }
                else { round("gobackward.\(repo.prefs.skipSeconds)", "Reculer", size: 50) { model.seek(by: -Double(repo.prefs.skipSeconds)) } }
                round(model.paused ? "play.fill" : "pause.fill", model.paused ? "Lecture" : "Pause", size: 66, white: true) { model.togglePlay() }.opacity(model.buffering && !model.paused ? 0 : 1)
                if item.isLive { if let onZap { round("chevron.up", "Chaîne suivante", size: 50) { onZap(1) } } }
                else { round("goforward.\(repo.prefs.skipSeconds)", "Avancer", size: 50) { model.seek(by: Double(repo.prefs.skipSeconds)) } }
            }
        }
    }

    private var pills: some View {
        ScrollView(.horizontal, showsIndicators: false) {
            HStack(spacing: 10) {
                if let onNext { Pill("Épisode suivant", icon: "forward.end.fill") { ui.touch(); onNext() } }
                let names = model.chosen.map { $0.label.components(separatedBy: " · ")[0] }.joined(separator: " + ")
                Pill(names.isEmpty ? "Sous-titres" : names, icon: "captions.bubble", selected: !names.isEmpty) { ui.show(.subtitles) }
                Pill("Audio", icon: "waveform") { ui.show(.audio) }
                Pill(model.aspect.label, icon: "aspectratio", selected: model.aspect != .fit) {
                    ui.touch(); let all = Aspect.allCases; model.aspect = all[(all.firstIndex(of: model.aspect)! + 1) % all.count]
                }
                if let onMulti { Pill("Multi-écran", icon: "rectangle.split.2x2", action: onMulti) }
                if item.isLive, let key = item.key {
                    let on = repo.prefs.marks.isFavorite(key)
                    Pill(icon: on ? "heart.fill" : "heart", selected: on, label: on ? "Retirer des favoris" : "Ajouter aux favoris") { ui.touch(); repo.prefs.toggleFavorite(key) }
                }
            }
        }
        .scrollBounceBehavior(.basedOnSize, axes: .horizontal)
    }

    private func round(_ icon: String, _ label: String, size: CGFloat, white: Bool = false, action: @escaping () -> Void) -> some View {
        Button { ui.touch(); action() } label: {
            Image(systemName: icon).font(.system(size: size * 0.42, weight: .medium)).foregroundStyle(white ? Lumos.onFocus : .white).frame(width: size, height: size)
                .background(white ? Lumos.focus : Lumos.glass, in: .circle).overlay(Circle().strokeBorder(white ? .clear : Lumos.border, lineWidth: 1)).contentShape(.circle)
        }
        .accessibilityLabel(label)
    }

    // Panneaux

    private var panel: some View {
        HStack {
            Color.clear.contentShape(.rect).onTapGesture { ui.show(.none) }
            VStack(alignment: .leading, spacing: 8) {
                HStack {
                    Text(ui.panel == .subtitles ? "Sous-titres" : "Audio").font(.headlineLarge)
                    Spacer()
                    round("xmark", "Fermer", size: 34) { ui.show(.none) }
                }
                .padding(.horizontal, 8)
                if ui.panel == .subtitles, !model.texts.isEmpty { Text("La première langue s'affiche en grand, la seconde en petit.").font(.bodySmall).foregroundStyle(Lumos.tertiary).padding(.horizontal, 8) }
                ScrollView {
                    VStack(spacing: 4) { if ui.panel == .subtitles { textRows } else { audioRows } }
                }
            }
            .padding(14).frame(width: 330).glassPanel().padding(.vertical, 12)
        }
    }

    @ViewBuilder private var textRows: some View {
        ListRow(title: "Désactivés", trailing: model.chosen.isEmpty ? "✓" : nil, selected: model.chosen.isEmpty) { model.clearText(); savePick() }
        ForEach(model.texts) { t in
            let i = model.chosen.firstIndex { $0.id == t.id }
            ListRow(title: t.label, trailing: i.map { $0 == 0 ? "1 · Grand" : "2 · Petit" }, selected: i != nil) { model.toggleText(t); savePick() }
        }
        if model.texts.isEmpty { Text(item.isLive ? "Cette chaîne n'a pas de sous-titres." : "Ce fichier n'a pas de sous-titres.").font(.bodyMedium).foregroundStyle(Lumos.secondary).padding(16) }
    }
    /// Le choix devient celui des prochains films.
    private func savePick() { repo.prefs.subtitleLanguages = model.chosen.map { Languages.normalize($0.language) ?? "und" } }

    @ViewBuilder private var audioRows: some View {
        ForEach(model.audio) { t in ListRow(title: t.label, trailing: t.selected ? "✓" : nil, selected: t.selected) { model.selectAudio(t) } }
        if model.audio.isEmpty { Text("Aucune piste audio.").font(.bodyMedium).foregroundStyle(Lumos.secondary).padding(16) }
    }
}

/// Barre d'avancement à glisser ; la bulle montre l'instant visé.
private struct SeekBar: View {
    let ui: ControlsState, model: PlayerModel
    var body: some View {
        let at = ui.scrub ?? model.position, total = max(model.duration, 1)
        HStack(spacing: 14) {
            Text(time(at)).frame(minWidth: 52, alignment: .leading)
            GeometryReader { g in
                let x = g.size.width * min(1, at / total), held = ui.scrub != nil
                ZStack(alignment: .leading) {
                    Capsule().fill(.white.opacity(0.25)).frame(height: held ? 8 : 5)
                    Capsule().fill(.white).frame(width: x, height: held ? 8 : 5)
                    Circle().fill(.white).frame(width: held ? 24 : 16, height: held ? 24 : 16).position(x: x, y: g.size.height / 2)
                    if held {
                        Text(time(at)).font(.titleLarge).foregroundStyle(Lumos.onFocus).padding(.horizontal, 14).padding(.vertical, 6).background(Lumos.focus, in: .capsule).fixedSize()
                            .position(x: min(max(x, 40), g.size.width - 40), y: -24)
                    }
                }
                .frame(maxHeight: .infinity).contentShape(.rect)
                .animation(.easeOut(duration: 0.15), value: held)
                .gesture(DragGesture(minimumDistance: 0)
                    .onChanged { if model.duration > 0 { ui.scrub = min(1, max(0, $0.location.x / g.size.width)) * total } }
                    .onEnded { _ in if let s = ui.scrub { model.seek(to: s) }; ui.scrub = nil; ui.touch() })
            }
            .frame(height: 34)
            Text("−" + time(total - at)).frame(minWidth: 58, alignment: .trailing)
        }
        .font(.bodyMedium).monospacedDigit().foregroundStyle(Lumos.secondary)
        .accessibilityElement(children: .ignore).accessibilityLabel("Avancement").accessibilityValue("\(time(at)) sur \(time(total))")
        .accessibilityAdjustableAction { model.seek(by: $0 == .increment ? 30 : -30) }
    }
}
