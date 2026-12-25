import UIKit
import Libmpv

/// Surface Metal où mpv dessine. MoltenVK la réduit parfois à 1×1 pour forcer une image : on l'ignore.
final class VideoLayer: CAMetalLayer {
    override var drawableSize: CGSize {
        get { super.drawableSize }
        set { if newValue.width > 1, newValue.height > 1 { super.drawableSize = newValue } }
    }
}

/// mpv ne sait pas changer de taille en cours de lecture : il dessine toujours sur une toile aux dimensions de l'écran
/// (en paysage), et c'est iOS qui la met à l'échelle de la vue, y compris pendant les animations.
final class VideoView: UIView {
    let video = VideoLayer()
    private let canvas: CGSize
    /// Vignette : la toile remplit la vue (ses bandes noires débordent). Sinon elle y tient en entier.
    var fills = false { didSet { setNeedsLayout() } }

    init(light: Bool) {
        let s = UIScreen.main.bounds.size, scale = min(UIScreen.main.scale, light ? 2 : 3)
        canvas = CGSize(width: max(s.width, s.height), height: min(s.width, s.height))
        super.init(frame: CGRect(origin: .zero, size: canvas))
        backgroundColor = .black
        clipsToBounds = true
        isUserInteractionEnabled = false
        video.framebufferOnly = true
        video.backgroundColor = UIColor.black.cgColor
        video.contentsScale = scale
        video.bounds = CGRect(origin: .zero, size: canvas)
        video.drawableSize = CGSize(width: canvas.width * scale, height: canvas.height * scale)
        layer.addSublayer(video)
    }
    required init?(coder: NSCoder) { fatalError() }

    override func layoutSubviews() {
        super.layoutSubviews()
        guard bounds.width > 1, bounds.height > 1 else { return }
        let x = bounds.width / canvas.width, y = bounds.height / canvas.height, k = fills ? max(x, y) : min(x, y)
        video.position = CGPoint(x: bounds.midX, y: bounds.midY)
        video.setAffineTransform(CGAffineTransform(scaleX: k, y: k))
    }
}

/// Le moteur vidéo. Toutes les nouvelles arrivent sur le fil principal par `onEvent`.
final class Mpv: @unchecked Sendable {
    enum Event {
        case loaded, restarted, ended(error: Bool)
        case time(Double), duration(Double), paused(Bool), waiting(Bool), tracks, first(String), second(String), log(String)
    }

    private var handle: OpaquePointer?
    private let queue = DispatchQueue(label: "mpv", qos: .userInitiated)
    private let view: VideoView
    var onEvent: (@MainActor (Event) -> Void)?

    /// `light` : vignette du multi-écran, avec moins d'avance en mémoire.
    init(view: VideoView, light: Bool, audioLanguage: String) {
        self.view = view
        handle = mpv_create()
        guard handle != nil else { return }
        var layer = Int64(Int(bitPattern: Unmanaged.passUnretained(view.video).toOpaque()))
        mpv_set_option(handle, "wid", MPV_FORMAT_INT64, &layer)
        var options = [
            "config": "no", "load-scripts": "no", "osd-level": "0", "input-default-bindings": "no", "input-vo-keyboard": "no", "terminal": "no",
            "idle": "yes", "keep-open": "no", "force-window": "no",
            "vo": "gpu-next", "gpu-api": "vulkan", "gpu-context": "moltenvk", "profile": "fast", "video-rotate": "no", "deinterlace": "auto",
            "user-agent": Http.userAgent, "network-timeout": "20", "cache": "yes",
            "demuxer-max-bytes": light ? "16MiB" : "96MiB", "demuxer-max-back-bytes": light ? "2MiB" : "24MiB", "demuxer-readahead-secs": light ? "20" : "120",
            "cache-pause-wait": light ? "2" : "3",
            // Une coupure en plein film est reprise à l'endroit exact, sans tout relancer.
            "stream-lavf-o": "reconnect=1,reconnect_streamed=1,reconnect_on_network_error=1,reconnect_delay_max=6",
            "audio-channels": "stereo", "sid": "no", "secondary-sid": "no", "sub-visibility": "no", "secondary-sub-visibility": "no", "sub-auto": "no",
        ]
        #if targetEnvironment(simulator)
        options["hwdec"] = "no"
        #else
        options["hwdec"] = "videotoolbox"
        #endif
        if !audioLanguage.isEmpty { options["alang"] = audioLanguage }
        for (k, v) in options where mpv_set_option_string(handle, k, v) < 0 { assertionFailure("mpv : option refusée \(k)") }
        mpv_request_log_messages(handle, "warn")
        guard mpv_initialize(handle) >= 0 else { mpv_destroy(handle); handle = nil; return }
        for (i, name) in ["time-pos", "duration"].enumerated() { mpv_observe_property(handle, UInt64(i + 1), name, MPV_FORMAT_DOUBLE) }
        for (i, name) in ["pause", "paused-for-cache"].enumerated() { mpv_observe_property(handle, UInt64(i + 3), name, MPV_FORMAT_FLAG) }
        for (i, name) in ["sub-text", "secondary-sub-text"].enumerated() { mpv_observe_property(handle, UInt64(i + 5), name, MPV_FORMAT_STRING) }
        mpv_observe_property(handle, 7, "track-list", MPV_FORMAT_NONE)
        mpv_set_wakeup_callback(handle, { Unmanaged<Mpv>.fromOpaque($0!).takeUnretainedValue().drain() }, Unmanaged.passUnretained(self).toOpaque())
    }

    private func drain() {
        queue.async { [weak self] in
            guard let self, let h = handle else { return }
            var events: [Event] = []
            while let e = mpv_wait_event(h, 0)?.pointee, e.event_id != MPV_EVENT_NONE {
                switch e.event_id {
                case MPV_EVENT_FILE_LOADED: events.append(.loaded)
                case MPV_EVENT_PLAYBACK_RESTART: events.append(.restarted)
                case MPV_EVENT_END_FILE:
                    let reason = e.data.assumingMemoryBound(to: mpv_event_end_file.self).pointee.reason
                    if reason == MPV_END_FILE_REASON_EOF { events.append(.ended(error: false)) }
                    if reason == MPV_END_FILE_REASON_ERROR { events.append(.ended(error: true)) }
                case MPV_EVENT_LOG_MESSAGE:
                    if let t = e.data.assumingMemoryBound(to: mpv_event_log_message.self).pointee.text { events.append(.log(String(cString: t))) }
                case MPV_EVENT_PROPERTY_CHANGE:
                    let p = e.data.assumingMemoryBound(to: mpv_event_property.self).pointee
                    let number = p.format == MPV_FORMAT_DOUBLE ? p.data.assumingMemoryBound(to: Double.self).pointee : nil
                    let flag = p.format == MPV_FORMAT_FLAG && p.data.assumingMemoryBound(to: Int32.self).pointee != 0
                    let text = p.format == MPV_FORMAT_STRING ? p.data.assumingMemoryBound(to: UnsafePointer<CChar>?.self).pointee.map { String(cString: $0) } : nil
                    switch e.reply_userdata {
                    case 1: if let number { events.append(.time(number)) }
                    case 2: events.append(.duration(number ?? 0))
                    case 3: events.append(.paused(flag))
                    case 4: events.append(.waiting(flag))
                    case 5: events.append(.first(text ?? ""))
                    case 6: events.append(.second(text ?? ""))
                    default: events.append(.tracks)
                    }
                default: break
                }
            }
            if !events.isEmpty { DispatchQueue.main.async { [weak self] in MainActor.assumeIsolated { for e in events { self?.onEvent?(e) } } } }
        }
    }

    func command(_ args: String...) {
        queue.async { [weak self] in
            guard let h = self?.handle else { return }
            var c: [UnsafePointer<CChar>?] = args.map { UnsafePointer(strdup($0)) } + [nil]
            mpv_command(h, &c)
            for p in c { free(UnsafeMutablePointer(mutating: p)) }
        }
    }

    func set(_ name: String, _ value: String) { queue.async { [weak self] in if let h = self?.handle { mpv_set_property_string(h, name, value) } } }

    /// Pistes du fichier, au format JSON de mpv.
    func tracks() async -> [JSON] {
        await withCheckedContinuation { done in
            queue.async { [weak self] in
                guard let h = self?.handle, let c = mpv_get_property_string(h, "track-list") else { done.resume(returning: []); return }
                let list = (try? JSONSerialization.jsonObject(with: Data(String(cString: c).utf8))) as? [JSON]
                mpv_free(c)
                done.resume(returning: list ?? [])
            }
        }
    }

    /// Arrête tout. La vue est gardée en vie jusqu'à ce que mpv ait fini de dessiner dedans.
    func close() {
        onEvent = nil
        queue.async { [self] in
            guard let h = handle else { return }
            handle = nil
            mpv_set_wakeup_callback(h, nil, nil)
            mpv_terminate_destroy(h)
            DispatchQueue.main.async { [view] in view.removeFromSuperview() }
        }
    }
}
