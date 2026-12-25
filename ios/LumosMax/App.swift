import SwiftUI
import AVFoundation
import Observation

@main
struct LumosMaxApp: App {
    @UIApplicationDelegateAdaptor(AppDelegate.self) private var delegate
    @State private var repo = Repository()
    @State private var nav = Navigator()

    var body: some Scene {
        WindowGroup {
            RootView().environment(repo).environment(nav).preferredColorScheme(.dark).tint(.white).foregroundStyle(.white).font(.bodyLarge)
        }
    }
}

final class AppDelegate: NSObject, UIApplicationDelegate {
    static var orientations: UIInterfaceOrientationMask = UIDevice.current.userInterfaceIdiom == .pad ? .all : .portrait

    func application(_ app: UIApplication, didFinishLaunchingWithOptions options: [UIApplication.LaunchOptionsKey: Any]?) -> Bool {
        // Le son sort même si l'iPhone est en mode silencieux, comme dans toute app vidéo.
        try? AVAudioSession.sharedInstance().setCategory(.playback, mode: .moviePlayback)
        return true
    }
    func application(_ app: UIApplication, supportedInterfaceOrientationsFor window: UIWindow?) -> UIInterfaceOrientationMask { Self.orientations }

    /// Les vidéos s'ouvrent en paysage, le reste de l'app est en portrait (sur iPad : libre).
    static func video(_ on: Bool) {
        let pad = UIDevice.current.userInterfaceIdiom == .pad
        orientations = on ? .landscape : pad ? .all : .portrait
        UIApplication.shared.isIdleTimerDisabled = on
        try? AVAudioSession.sharedInstance().setActive(on, options: on ? [] : .notifyOthersOnDeactivation)
        guard let scene = UIApplication.shared.connectedScenes.first as? UIWindowScene else { return }
        scene.windows.forEach { $0.rootViewController?.setNeedsUpdateOfSupportedInterfaceOrientations() }
        scene.requestGeometryUpdate(.iOS(interfaceOrientations: orientations))
    }
}

enum Root: Equatable { case intro, profiles, loading(Profile, refresh: Bool), login, home }
/// Ce qui passe par-dessus tout, en plein écran.
enum Video: Equatable { case player([Playable], Int), multi([Channel]) }

@MainActor @Observable
final class Navigator {
    private(set) var root = Root.intro
    /// Change à chaque nouvelle session (profil, actualisation) : l'accueil repart alors de zéro.
    private(set) var session = 0
    var video: Video?
    var addingAccount = false
    /// Mosaïque quittée un instant pour une chaîne en plein écran : on y revient en fermant le lecteur.
    @ObservationIgnored var waitingMulti: [Channel]?

    /// Les deux changent dans la même transaction : sinon l'écran qui part redémarre avec la nouvelle session avant de s'effacer.
    func go(_ to: Root) { withAnimation(.easeInOut(duration: root == .intro ? 1 : 0.5)) { session += 1; root = to } }
    func play(_ queue: [Playable], _ index: Int = 0) { open(.player(queue, index)) }
    func open(_ v: Video) { AppDelegate.video(true); withAnimation(.easeInOut(duration: 0.3)) { video = v } }
    func closeVideo() {
        if let m = waitingMulti { waitingMulti = nil; open(.multi(m)); return }
        withAnimation(.easeInOut(duration: 0.3)) { video = nil }
        AppDelegate.video(false)
    }
}

struct RootView: View {
    @Environment(Repository.self) private var repo
    @Environment(Navigator.self) private var nav

    var body: some View {
        @Bindable var nav = nav
        ZStack {
            Color.black.ignoresSafeArea()
            ZStack {
                switch nav.root {
                case .intro: IntroScreen().transition(.opacity).zIndex(2)
                case .profiles: ProfileScreen().transition(.opacity)
                case let .loading(p, refresh): LoadingScreen(profile: p, refresh: refresh, session: nav.session).id(nav.session).transition(.opacity).zIndex(1)
                case .login: LoginScreen().transition(.opacity)
                case .home: HomeScreen().id(nav.session).transition(.opacity)
                }
            }
            // L'écran du dessous reste vivant : on le retrouve exactement où on l'avait laissé.
            .opacity(nav.video == nil ? 1 : 0).accessibilityHidden(nav.video != nil)
            if let v = nav.video {
                Group {
                    switch v {
                    case let .player(queue, i): PlayerScreen(queue: queue, index: i)
                    case let .multi(channels): MultiScreen(channels: channels)
                    }
                }
                .zIndex(5).transition(.opacity)
            }
        }
        .sheet(isPresented: $nav.addingAccount) { LoginScreen().presentationBackground(.black).presentationCornerRadius(28) }
    }
}
