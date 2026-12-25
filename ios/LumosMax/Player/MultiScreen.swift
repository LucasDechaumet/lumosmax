import SwiftUI

struct Corner: Equatable { let right: Bool, bottom: Bool }

/// Jusqu'à quatre chaînes à la fois ; l'ordre est celui des places, la première est l'écran principal.
/// À deux ou trois, il garde toutes les commandes du lecteur ; une petite fenêtre se déplace au doigt, un appui
/// la met en grand, un appui long permet de la changer ou de la supprimer. À quatre : une mosaïque, le son suit l'appui.
struct MultiScreen: View {
    @State var channels: [Channel]
    @Environment(Repository.self) private var repo
    @Environment(Navigator.self) private var nav
    @Environment(\.scenePhase) private var phase
    @State private var ui = ControlsState()
    @State private var models: [String: PlayerModel] = [:]
    /// Coins de l'écran principal (utile à trois), puis des deux petites fenêtres : toujours différents.
    @State private var corners: [Corner] = []
    @State private var active = 0
    @State private var picking: Int?
    @State private var menu: Channel?
    @State private var drag: (id: String, by: CGSize)?
    @State private var asleep = false
    @State private var hint = 1

    private var floating: Bool { channels.count <= 3 }

    var body: some View {
        GeometryReader { g in
            let size = CGSize(width: g.size.width + g.safeAreaInsets.leading + g.safeAreaInsets.trailing, height: g.size.height + g.safeAreaInsets.top + g.safeAreaInsets.bottom)
            let inset = max(g.safeAreaInsets.leading, g.safeAreaInsets.trailing)
            ZStack(alignment: .topLeading) {
                Color.black
                if !corners.isEmpty {
                    // Parcours dans un ordre fixe : échanger deux places ne recrée ni ne déplace les lecteurs.
                    ForEach(channels.sorted { $0.id < $1.id }) { ch in
                        if let slot = channels.firstIndex(of: ch), let m = models[ch.id] { tile(ch, m, slot, size, inset) }
                    }
                    if floating, picking == nil, let main = channels.first, let m = models[main.id] {
                        PlayerControls(ui: ui, model: m, item: main.playable, onClose: { nav.closeVideo() }, onMulti: channels.count < 4 ? { withAnimation { picking = channels.count } } : nil, onZap: zap,
                                       subtitleRect: place(0, size, inset)).id(main.id)
                            .padding(g.safeAreaInsets).zIndex(6) // au-dessus des petites fenêtres
                    }
                    if hint > 0, picking == nil, channels.count > 1, !(floating && ui.overlay) { tips.zIndex(7) }
                    if let i = picking {
                        ChannelPicker(cancel: cancelPick) { pick($0, at: i) }.padding(.horizontal, inset).padding(.vertical, 14).background(.black.opacity(0.7)).zIndex(8).transition(.opacity)
                    }
                }
            }
            .frame(width: size.width, height: size.height).ignoresSafeArea()
        }
        .background(.black).foregroundStyle(.white).statusBarHidden().persistentSystemOverlays(.hidden)
        .onAppear {
            guard corners.isEmpty else { return }
            let c = repo.prefs.pipCorner
            corners = [Corner(right: !c.right, bottom: !c.bottom), c, Corner(right: c.right, bottom: !c.bottom)]
            ui.overlay = false
            if channels.count < 2 { picking = channels.count }
            sync()
        }
        .onDisappear { models.values.forEach { $0.close() }; models = [:] }
        .onChange(of: channels) { sync() }
        .onChange(of: active) { sound() }
        .onChange(of: phase) { _, p in
            if p == .background, !asleep { asleep = true; models.values.forEach { $0.stop() } }
            if p == .active, asleep { asleep = false; models.values.forEach { $0.resume() } }
        }
        .pausesOnInterruption { channels.first.flatMap { models[$0.id] }?.pause() }
        .task(id: "\(hint)|\(picking == nil)") { if hint > 0, picking == nil { try? await Task.sleep(for: .seconds(6)); if !Task.isCancelled { withAnimation { hint = 0 } } } }
        .confirmationDialog(menu?.name ?? "", isPresented: Binding(get: { menu != nil }, set: { if !$0 { menu = nil } }), titleVisibility: .visible, presenting: menu) { ch in
            if let slot = channels.firstIndex(of: ch) {
                if floating, slot > 0 { Button("Mettre en grand") { promote(slot) } }
                if !floating { Button("Plein écran") { full(ch, comeBack: true) } }
                Button("Changer de chaîne") { withAnimation { picking = slot } }
                Button("Supprimer l'écran", role: .destructive) { remove(slot) }
            }
        }
    }

    // Écrans

    private func place(_ slot: Int, _ s: CGSize, _ inset: CGFloat) -> CGRect {
        let n = channels.count
        func corner(_ c: Corner, _ w: CGFloat, _ h: CGFloat, _ mx: CGFloat, _ my: CGFloat) -> CGRect { CGRect(x: c.right ? s.width - w - mx : mx, y: c.bottom ? s.height - h - my : my, width: w, height: h) }
        if n > 3 {
            let gap: CGFloat = 8, h = (s.height - gap) / 2, w = min(h * 16 / 9, (s.width - gap) / 2)
            return CGRect(x: s.width / 2 + (slot % 2 == 0 ? -w - gap / 2 : gap / 2), y: slot < 2 ? 0 : h + gap, width: w, height: h)
        }
        if slot == 0 {
            if n < 3 { return CGRect(origin: .zero, size: s) }
            let h = s.height * 0.92; return corner(corners[0], h * 16 / 9, h, inset * 0.85, s.height * 0.04)
        }
        let w = s.width * (n == 3 ? 0.27 : 0.3)
        return corner(corners[slot], w, w * 9 / 16, max(16, inset * 0.85), 18)
    }

    private func tile(_ ch: Channel, _ m: PlayerModel, _ slot: Int, _ size: CGSize, _ inset: CGFloat) -> some View {
        let small = floating && slot > 0, r = place(slot, size, inset), audible = slot == (floating ? 0 : active)
        let held = drag?.id == ch.id
        return ZStack {
            VideoSurface(model: m, fills: small || !floating || channels.count == 3)
            if let e = m.error { Text(e).font(.bodySmall).foregroundStyle(Lumos.secondary).multilineTextAlignment(.center).padding(12) } else if m.buffering { Spinner(size: small ? 26 : 38) }
            if !floating || small && (hint > 0 || ui.overlay) {
                HStack(spacing: 7) {
                    if audible { Image(systemName: "speaker.wave.2.fill").font(.system(size: 11)).accessibilityLabel("Son actif") }
                    Text(ch.name).font(.labelMedium).lineLimit(1)
                    Spacer(minLength: 0)
                }
                .padding(.horizontal, 12).padding(.vertical, 8).background(LinearGradient(colors: [.clear, .black.opacity(0.7)], startPoint: .top, endPoint: .bottom))
                .frame(maxHeight: .infinity, alignment: .bottom)
            }
        }
        .frame(width: r.width, height: r.height).background(Lumos.elevated)
        .clipShape(.rect(cornerRadius: small ? 14 : 0))
        .overlay { if small { RoundedRectangle(cornerRadius: 14).strokeBorder(held ? .white : .white.opacity(0.35), lineWidth: held ? 3 : 1) } else if !floating, audible { Rectangle().strokeBorder(.white, lineWidth: 2) } }
        .contentShape(.rect)
        .onTapGesture { tapped(ch, slot) }
        .onLongPressGesture(minimumDuration: 0.45) { if channels.count > 1 { menu = ch } }
        .highPriorityGesture(DragGesture(minimumDistance: 12, coordinateSpace: .global).onChanged { drag = (ch.id, $0.translation) }.onEnded { v in
            let c = Corner(right: r.midX + v.predictedEndTranslation.width > size.width / 2, bottom: r.midY + v.predictedEndTranslation.height > size.height / 2)
            withAnimation(.spring(duration: 0.35)) { drag = nil; move(slot, to: c) }
        }, including: small ? .all : .subviews)
        .offset(x: r.minX + (held ? drag!.by.width : 0), y: r.minY + (held ? drag!.by.height : 0))
        .animation(.easeInOut(duration: 0.32), value: r)
        .zIndex(small ? 5 : 0)
        .accessibilityElement(children: .combine).accessibilityLabel(ch.name).accessibilityAddTraits(.isButton)
        .accessibilityAction(named: "Changer ou supprimer") { menu = ch }
    }

    private var tips: some View {
        HStack(spacing: 12) {
            if !floating { Pill(icon: "xmark", label: "Fermer") { nav.closeVideo() } }
            Text(floating ? "Glisser : déplacer   ·   Toucher : mettre en grand   ·   Appui long : changer" : "Toucher : son   ·   Appui long : changer ou supprimer").font(.labelMedium)
                .padding(.horizontal, 18).padding(.vertical, 10).glassPanel(20).allowsHitTesting(false)
        }
        .frame(maxWidth: .infinity, maxHeight: .infinity, alignment: .top).padding(.top, 18).transition(.opacity)
    }

    // Actions

    private func tapped(_ ch: Channel, _ slot: Int) {
        if floating { if slot == 0 { ui.toggle() } else { promote(slot) }; return }
        if active == slot, hint > 0 { menu = ch }
        active = slot; hint += 1
    }

    /// Crée les lecteurs manquants, ferme ceux des chaînes retirées.
    private func sync() {
        let keep = Set(channels.map(\.id)), all = repo.library.channels, prefs = repo.prefs
        for (id, m) in models where !keep.contains(id) { m.close(); models[id] = nil }
        var delay = 0.0
        for (slot, ch) in channels.enumerated() where models[ch.id] == nil {
            let m = PlayerModel(light: true, audioLanguage: prefs.audioLanguage) { prefs.subtitleLanguages }
            models[ch.id] = m
            let wait = delay; delay += 0.4 // laisse le premier flux s'ouvrir
            Task {
                var lighter = await Task.detached { Variants.lighter(ch, in: all) }.value
                if wait > 0 { try? await Task.sleep(for: .seconds(wait)) }
                guard models[ch.id] === m else { return }
                // La quatrième vignette n'a pas besoin de la pleine qualité.
                let source = slot >= 3 ? lighter.popLast() ?? ch : ch
                m.onWeakNetwork = { if !lighter.isEmpty { m.play(lighter.removeFirst().playable) } }
                m.play(source.playable)
            }
        }
        if active >= channels.count { active = 0 }
        sound()
    }

    /// Le son et les sous-titres vont à un seul écran.
    private func sound() {
        for (slot, ch) in channels.enumerated() {
            models[ch.id]?.muted = slot != (floating ? 0 : active)
            models[ch.id]?.wantsSubtitles = floating && slot == 0
            if slot > 0 || !floating { models[ch.id]?.aspect = .fit }
        }
    }

    private func promote(_ slot: Int) { withAnimation(.easeInOut(duration: 0.32)) { channels.swapAt(0, slot); hint += 1 } }

    /// Pose l'écran déplacé dans un coin ; celui qui l'occupait prend sa place.
    private func move(_ slot: Int, to c: Corner) {
        let from = corners[slot]
        corners = corners.enumerated().map { $0.offset == slot ? c : $0.element == c ? from : $0.element }
        repo.prefs.pipCorner = corners[1]
    }

    private func remove(_ slot: Int) {
        if channels.count == 2 { full(channels[1 - slot], comeBack: false); return }
        // La petite fenêtre restante garde son coin.
        if channels.count == 3, slot == 1 { corners.swapAt(1, 2); repo.prefs.pipCorner = corners[1] }
        withAnimation(.easeInOut(duration: 0.32)) { _ = channels.remove(at: slot); active = 0; hint += 1 }
    }

    private func full(_ ch: Channel, comeBack: Bool) {
        models.values.forEach { $0.stop() } // libère les connexions avant d'ouvrir le lecteur
        let all = repo.library.channels
        nav.waitingMulti = comeBack ? channels : nil
        nav.open(.player(all.map(\.playable), all.firstIndex(of: ch) ?? 0))
    }

    private func zap(_ by: Int) {
        let all = repo.library.channels
        guard all.count > channels.count, let main = channels.first, var i = all.firstIndex(of: main) else { return }
        repeat { i = (i + by + all.count) % all.count } while channels.contains(all[i])
        channels[0] = all[i]
    }

    private func cancelPick() {
        withAnimation { picking = nil }
        // Rien choisi : une seule chaîne n'a pas besoin du multi-écran.
        if channels.isEmpty { nav.closeVideo() } else if channels.count == 1 { full(channels[0], comeBack: false) }
    }

    private func pick(_ ch: Channel, at i: Int) {
        guard !channels.contains(ch) else { return }
        withAnimation(.easeInOut(duration: 0.32)) {
            picking = nil; ui.overlay = false; hint += 1
            if i < channels.count { channels[i] = ch } else { channels.append(ch) }
            active = i
        }
    }
}

/// Choix d'une chaîne : catégories à gauche, chaînes à droite.
private struct ChannelPicker: View {
    let cancel: () -> Void, pick: (Channel) -> Void
    @Environment(Repository.self) private var repo
    @State private var selected = ""

    var body: some View {
        let lib = repo.library, marks = repo.prefs.marks, recent = marks.recentIds("ch:")
        let categories = (recent.isEmpty ? [] : [Category(id: "r", name: "Vues récemment")]) + (marks.favorites.contains { $0.hasPrefix("ch:") } ? [Category(id: "f", name: "Favoris")] : []) + lib.liveCategories
        let current = selected.isEmpty ? categories.first?.id ?? "" : selected
        let list = current == "r" ? Lumos.pick(recent, lib.channels) : current == "f" ? lib.channels.filter { marks.isFavorite($0.key) } : lib.channels.filter { $0.categoryId == current }
        HStack(spacing: 14) {
            VStack(alignment: .leading, spacing: 6) {
                HStack { Text("Ajouter un écran").font(.headlineMedium); Spacer(); Pill(icon: "xmark", label: "Fermer", action: cancel) }.padding(.leading, 10)
                ScrollView { LazyVStack(spacing: 4) { ForEach(categories) { c in ListRow(title: c.name, selected: c.id == current) { selected = c.id } } } }
            }
            .padding(12).frame(maxWidth: 320).glassPanel()
            ScrollView {
                LazyVStack(spacing: 4) {
                    ForEach(list) { ch in
                        Button { pick(ch) } label: { HStack(spacing: 14) { ChannelLogo(url: ch.logo, size: 32); Text(ch.name).font(.titleMedium).lineLimit(1); Spacer() }.padding(8).contentShape(.rect) }
                    }
                }
                .padding(12)
            }
            .id(current).glassPanel()
        }
        .frame(maxWidth: .infinity, maxHeight: .infinity)
    }
}

extension Lumos { static func pick(_ ids: [String], _ all: [Channel]) -> [Channel] { LumosMax.pick(ids, from: all) } }
