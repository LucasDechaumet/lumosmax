import SwiftUI
import AVFoundation

/// Appel ou casque débranché : la lecture se met en pause, comme dans toute app vidéo.
extension View {
    func pausesOnInterruption(_ action: @escaping () -> Void) -> some View {
        onReceive(NotificationCenter.default.publisher(for: AVAudioSession.interruptionNotification).receive(on: RunLoop.main)) { n in
            if n.userInfo?[AVAudioSessionInterruptionTypeKey] as? UInt == AVAudioSession.InterruptionType.began.rawValue { action() }
        }
        .onReceive(NotificationCenter.default.publisher(for: AVAudioSession.routeChangeNotification).receive(on: RunLoop.main)) { n in
            if n.userInfo?[AVAudioSessionRouteChangeReasonKey] as? UInt == AVAudioSession.RouteChangeReason.oldDeviceUnavailable.rawValue { action() }
        }
    }
}

struct PlayerScreen: View {
    let queue: [Playable]
    @State var index: Int
    @Environment(Repository.self) private var repo
    @Environment(Navigator.self) private var nav
    @Environment(\.scenePhase) private var phase
    @State private var model: PlayerModel?
    @State private var ui = ControlsState()
    @State private var notice: String?
    @State private var asleep = false
    @State private var skipped = 0 // secondes sautées par double appui, pour l'afficher
    @State private var skipShown = 0
    @State private var lastTap: (date: Date, at: CGPoint)?

    private var item: Playable { queue[index] }

    var body: some View {
        ZStack {
            Color.black.ignoresSafeArea()
            if let model {
                VideoSurface(model: model).ignoresSafeArea()
                gestures(model)
                if model.buffering, model.error == nil { Spinner().allowsHitTesting(false) }
                skipBubble
                PlayerControls(ui: ui, model: model, item: item, onClose: close, onNext: !item.isLive && index < queue.count - 1 ? { zap(1) } : nil,
                               onMulti: item.isLive ? openMulti : nil, onZap: queue.count > 1 ? zap : nil)
                if let e = model.error, ui.panel == .none { failure(e, model) }
                if let notice {
                    Text(notice).font(.bodySmall).foregroundStyle(Lumos.secondary).padding(.horizontal, 16).padding(.vertical, 8).glassPanel(20).frame(maxHeight: .infinity, alignment: .top).padding(.top, 16).allowsHitTesting(false).transition(.opacity)
                }
            }
        }
        .foregroundStyle(.white).statusBarHidden().persistentSystemOverlays(.hidden)
        .onAppear {
            guard model == nil else { return }
            let prefs = repo.prefs, m = PlayerModel(audioLanguage: prefs.audioLanguage) { prefs.subtitleLanguages }
            m.onEnded = { save(ended: true); if index < queue.count - 1, prefs.autoNext { index += 1 } else { close() } }
            model = m
        }
        .onDisappear { model?.close(); model = nil }
        .task(id: "\(index)|\(model == nil)") { await run() }
        .task(id: notice) { if notice != nil { try? await Task.sleep(for: .seconds(5)); if !Task.isCancelled { withAnimation { notice = nil } } } }
        // En arrière-plan le flux est coupé (il occupe une connexion de l'abonnement), puis repris au retour.
        .onChange(of: phase) { _, p in
            if p == .background, !asleep { save(); model?.stop(); asleep = true }
            if p == .active, asleep { asleep = false; model?.resume() }
        }
        .pausesOnInterruption { model?.pause() }
    }

    /// Lance la lecture à chaque changement de chaîne ou d'épisode.
    private func run() async {
        guard let model else { return }
        let item = item, prefs = repo.prefs
        withAnimation { ui.overlay = true }; ui.touch()
        if !item.isLive {
            model.onWeakNetwork = { withAnimation { notice = "Connexion lente : la vidéo prend de l'avance avant de continuer" } }
            model.play(item, from: prefs.resume(item.key))
            while !Task.isCancelled { try? await Task.sleep(for: .seconds(15)); if !Task.isCancelled, !model.paused, !model.buffering { save() } }
            return
        }
        let channels = repo.library.channels, mode = prefs.networkMode
        // Versions plus légères de la même chaîne, utilisées si le débit ne suit pas.
        var lighter: [Channel] = []
        if mode != .max, let ch = channels.first(where: { $0.id == item.channelId }) { lighter = await Task.detached { Variants.lighter(ch, in: channels) }.value }
        if Task.isCancelled { return }
        func switchTo(_ v: Channel) { var i = item; i.url = v.url; model.play(i); withAnimation { notice = "Qualité allégée : \(Variants.label(v))" } }
        model.onWeakNetwork = { if lighter.isEmpty { withAnimation { notice = "Connexion lente" } } else { switchTo(lighter.removeFirst()) } }
        if mode == .eco, let v = lighter.popLast() { lighter = []; switchTo(v) } else { model.play(item) }
        try? await Task.sleep(for: .seconds(8)) // un simple passage en zappant ne compte pas comme une lecture
        if !Task.isCancelled, model.error == nil, let key = item.key { prefs.record(key) }
    }

    private func save(ended: Bool = false) {
        guard let model, let key = item.key, !item.isLive, model.duration > 0 else { return }
        repo.prefs.record(key, ended ? model.duration : model.position, model.duration)
    }
    private func close() { save(); model?.stop(); nav.closeVideo() }
    private func zap(_ by: Int) { if queue.count > 1 { save(); index = (index + by + queue.count) % queue.count } }
    private func openMulti() {
        guard let ch = repo.library.channels.first(where: { $0.id == item.channelId }) else { return }
        model?.stop(); nav.open(.multi([ch]))
    }

    private func gestures(_ model: PlayerModel) -> some View {
        GeometryReader { g in
            Color.clear.contentShape(.rect)
                .gesture(SpatialTapGesture().onEnded { tapped($0.location, g.size.width, model) })
                .simultaneousGesture(DragGesture(minimumDistance: 40).onEnded { v in
                    guard item.isLive, ui.panel == .none, abs(v.translation.height) > 60, abs(v.translation.height) > abs(v.translation.width) * 1.5,
                          v.startLocation.y > 30, v.startLocation.y < g.size.height - 20 else { return }
                    zap(v.translation.height < 0 ? 1 : -1)
                })
        }
        .ignoresSafeArea()
        .accessibilityElement().accessibilityLabel("Vidéo").accessibilityHint("Affiche les commandes").accessibilityAddTraits(.isButton).accessibilityAction { ui.toggle() }
    }

    /// Un appui montre ou cache les commandes aussitôt ; un second au même endroit est un double appui.
    private func tapped(_ at: CGPoint, _ width: CGFloat, _ model: PlayerModel) {
        let near = lastTap.map { Date.now.timeIntervalSince($0.date) < 0.32 && hypot($0.at.x - at.x, $0.at.y - at.y) < 70 } ?? false
        let side = at.x < width / 2 ? -1 : 1
        guard near || !item.isLive && skipped != 0 && skipped.signum() == side else { lastTap = (.now, at); ui.toggle(); return }
        lastTap = nil
        withAnimation(.easeInOut(duration: 0.15)) { ui.overlay = false }
        if item.isLive { model.aspect = model.aspect == .fit ? .zoom : .fit; return }
        let by = side * repo.prefs.skipSeconds
        skipped = skipped.signum() == side ? skipped + by : by; skipShown += 1
        model.seek(by: Double(by))
    }

    @ViewBuilder private var skipBubble: some View {
        if skipped != 0 {
            Text("\(skipped > 0 ? "+" : "−")\(abs(skipped)) s").font(.headlineLarge).padding(.horizontal, 22).padding(.vertical, 12).glassPanel(24)
                .frame(maxWidth: .infinity, alignment: skipped > 0 ? .trailing : .leading).padding(.horizontal, 60).allowsHitTesting(false)
                .task(id: skipShown) { try? await Task.sleep(for: .milliseconds(800)); if !Task.isCancelled { skipped = 0 } }
        }
    }

    private func failure(_ message: String, _ model: PlayerModel) -> some View {
        VStack(spacing: 10) {
            Text("Lecture impossible").font(.headlineMedium)
            Text(message).font(.bodyMedium).foregroundStyle(Lumos.secondary).multilineTextAlignment(.center)
            HStack(spacing: 10) {
                Pill("Réessayer", icon: "arrow.clockwise", prominent: true) { model.resume() }
                if queue.count > 1 { Pill("Suivant", selected: true) { zap(1) } }
                Pill("Fermer") { close() }
            }
            .padding(.top, 8)
        }
        .padding(24).frame(maxWidth: 440).glassPanel()
    }
}
