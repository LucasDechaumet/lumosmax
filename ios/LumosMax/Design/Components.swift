import SwiftUI

/// Bouton pilule en verre dépoli ; `prominent` : l'action principale, blanche.
struct Pill: View {
    var text = ""
    var icon: String?
    var selected = false
    var prominent = false
    var label: String?
    var wide = false
    let action: () -> Void

    init(_ text: String = "", icon: String? = nil, selected: Bool = false, prominent: Bool = false, label: String? = nil, wide: Bool = false, action: @escaping () -> Void) {
        self.text = text; self.icon = icon; self.selected = selected; self.prominent = prominent; self.label = label; self.wide = wide; self.action = action
    }

    var body: some View {
        Button(action: action) {
            HStack(spacing: 8) {
                if let icon { Image(systemName: icon).font(.system(size: 15, weight: .medium)).frame(minWidth: 18).accessibilityHidden(true) }
                if !text.isEmpty { Text(text).font(.titleSmall).lineLimit(1) }
            }
            .padding(.horizontal, text.isEmpty ? 12 : 17).frame(height: 42).frame(maxWidth: wide ? .infinity : nil)
        }
        .buttonStyle(PillStyle(selected: selected, prominent: prominent))
        .accessibilityLabel(label ?? text)
        .accessibilityAddTraits(selected ? .isSelected : [])
    }
}

private struct PillStyle: ButtonStyle {
    let selected: Bool, prominent: Bool
    func makeBody(configuration c: Configuration) -> some View {
        let white = prominent || c.isPressed
        c.label
            .foregroundStyle(white ? Lumos.onFocus : selected ? Lumos.primary : Lumos.secondary)
            .background(white ? Lumos.focus.opacity(c.isPressed && prominent ? 0.8 : 1) : selected ? Lumos.glassStrong : Lumos.glass, in: .capsule)
            .overlay(Capsule().strokeBorder(white ? .clear : selected ? .white.opacity(0.5) : Lumos.border, lineWidth: 1))
            .contentShape(.capsule)
            .scaleEffect(c.isPressed ? 0.96 : 1)
            .animation(.easeOut(duration: 0.15), value: c.isPressed)
    }
}

/// Retour tactile commun aux tuiles : elles s'enfoncent et s'éclairent.
struct TileStyle: ButtonStyle {
    var radius: CGFloat = 16
    var fill = Lumos.tile
    func makeBody(configuration c: Configuration) -> some View {
        c.label
            .background(c.isPressed ? Lumos.tilePressed : fill)
            .clipShape(.rect(cornerRadius: radius))
            .overlay { if c.isPressed { RoundedRectangle(cornerRadius: radius).strokeBorder(.white.opacity(0.9), lineWidth: 2) } }
            .contentShape(.rect(cornerRadius: radius))
            .scaleEffect(c.isPressed ? 0.95 : 1)
            .animation(.easeOut(duration: 0.15), value: c.isPressed)
    }
}

/// Ligne de liste (catégories, réglages, pistes…).
struct ListRow: View {
    let title: String
    var subtitle: String?
    var icon: String?
    var trailing: String?
    var selected = false
    var danger = false
    let action: () -> Void

    var body: some View {
        Button(action: action) {
            HStack(spacing: 14) {
                if let icon { Image(systemName: icon).font(.system(size: 16)).frame(width: 22) }
                VStack(alignment: .leading, spacing: 2) {
                    Text(title).font(.titleMedium).lineLimit(1)
                    if let subtitle { Text(subtitle).font(.bodySmall).opacity(0.6).fixedSize(horizontal: false, vertical: true) }
                }
                Spacer(minLength: 8)
                if let trailing { Text(trailing).font(.bodyMedium).opacity(0.7).lineLimit(1) }
            }
            .multilineTextAlignment(.leading)
            .padding(.horizontal, 16).padding(.vertical, 12).frame(minHeight: 48)
        }
        .buttonStyle(RowStyle(selected: selected, danger: danger))
        .accessibilityAddTraits(selected ? .isSelected : [])
    }
}

private struct RowStyle: ButtonStyle {
    let selected: Bool, danger: Bool
    func makeBody(configuration c: Configuration) -> some View {
        c.label
            .foregroundStyle(c.isPressed ? Lumos.onFocus : danger ? Lumos.live : selected ? Lumos.primary : Color.white.opacity(0.85))
            .background(c.isPressed ? Lumos.focus : selected ? Lumos.glass : .clear, in: .rect(cornerRadius: 14))
            .contentShape(.rect)
    }
}

extension View {
    /// Le contenu qui défile s'efface en douceur sous l'en-tête, au lieu d'être coupé net.
    func scrollFade() -> some View {
        mask { VStack(spacing: 0) { LinearGradient(stops: [.init(color: .clear, location: 0.12), .init(color: .black.opacity(0.18), location: 0.4), .init(color: .black.opacity(0.7), location: 0.75), .init(color: .black, location: 1)], startPoint: .top, endPoint: .bottom).frame(height: 40); Color.black }.ignoresSafeArea(edges: .bottom) }
    }
    /// Le contenu qui défile s'efface sous l'heure et la batterie.
    func topFade() -> some View {
        overlay(alignment: .top) {
            GeometryReader { g in
                LinearGradient(colors: [.black.opacity(0.9), .black.opacity(0.7), .clear], startPoint: .top, endPoint: .bottom).frame(height: g.safeAreaInsets.top + 14).offset(y: -g.safeAreaInsets.top)
            }
            .allowsHitTesting(false)
        }
    }
    /// Panneau de verre aux coins arrondis.
    func glassPanel(_ radius: CGFloat = 26) -> some View {
        background(Lumos.panel, in: .rect(cornerRadius: radius)).overlay(RoundedRectangle(cornerRadius: radius).strokeBorder(Lumos.border, lineWidth: 1))
    }
    /// Panneau glissant depuis le bas, au style de l'app.
    func lumosSheet(_ detents: Set<PresentationDetent> = [.medium, .large]) -> some View {
        presentationDetents(detents).presentationDragIndicator(.visible).presentationCornerRadius(28).presentationBackground(Color(hex: 0x1A1A1D)).preferredColorScheme(.dark)
    }
}

/// Un choix, un appui : la liste complète dans un panneau.
struct ChoiceSheet: View {
    let title: String
    let options: [(id: String, name: String)]
    var selected: String?
    var details: [String: String] = [:]
    var danger: Set<String> = []
    let onSelect: (String) -> Void
    @Environment(\.dismiss) private var dismiss

    var body: some View {
        VStack(alignment: .leading, spacing: 0) {
            Text(title).font(.headlineLarge).lineLimit(2).padding(.horizontal, 28).padding(.top, 30).padding(.bottom, 10)
            ScrollViewReader { proxy in
                ScrollView {
                    LazyVStack(spacing: 4) {
                        ForEach(options, id: \.id) { o in
                            ListRow(title: o.name, subtitle: details[o.id], trailing: o.id == selected ? "✓" : nil, selected: o.id == selected, danger: danger.contains(o.id)) { dismiss(); onSelect(o.id) }.id(o.id)
                        }
                    }
                    .padding(.horizontal, 12).padding(.bottom, 20)
                }
                .onAppear { if let selected { proxy.scrollTo(selected, anchor: .center) } }
            }
        }
        .lumosSheet(options.count <= 3 ? [.height(CGFloat(120 + options.count * 74)), .large] : [.medium, .large])
    }
}

/// Barre de catégories : tout défile ensemble, jusqu'aux bords ; ☰ ouvre la liste complète.
struct CategoryBar: View {
    let categories: [Category]
    @Binding var selected: String
    var icons: [String: String] = [:]
    @State private var open = false

    var body: some View {
        ScrollViewReader { proxy in
            ScrollView(.horizontal, showsIndicators: false) {
                LazyHStack(spacing: 8) {
                    Pill(icon: "line.3.horizontal", label: "Toutes les catégories") { open = true }
                    ForEach(categories) { c in Pill(c.name, icon: icons[c.id], selected: c.id == selected) { selected = c.id }.id(c.id) }
                }
                .padding(.horizontal, Lumos.edge)
            }
            .frame(height: 44)
            .onChange(of: selected) { _, id in withAnimation { proxy.scrollTo(id, anchor: .center) } }
        }
        .sheet(isPresented: $open) {
            ChoiceSheet(title: "Catégories", options: categories.map { ($0.id, $0.name) }, selected: selected) { selected = $0 }
        }
    }
}

struct PageHeader: View {
    let title: String, detail: String
    var body: some View {
        VStack(alignment: .leading, spacing: 3) {
            Text(title).font(.displayMedium).lineLimit(1).minimumScaleFactor(0.7)
            Text(detail).font(.bodyMedium).foregroundStyle(Lumos.tertiary).lineLimit(1)
        }
        .frame(maxWidth: .infinity, alignment: .leading).padding(.horizontal, Lumos.edge).padding(.top, 10).padding(.bottom, 14)
        .accessibilityElement(children: .combine).accessibilityAddTraits(.isHeader)
    }
}

/// Pastille commune à « favori », « à voir » et « déjà vu ».
struct Badge: View {
    let icon: String, label: String
    var body: some View {
        Image(systemName: icon).font(.system(size: 10, weight: .semibold)).foregroundStyle(.white).frame(width: 23, height: 23)
            .background(.black.opacity(0.78), in: .circle).overlay(Circle().strokeBorder(Lumos.border, lineWidth: 1)).accessibilityLabel(label)
    }
}

/// En haut à droite : « à voir » et « déjà vu ». En bas : l'avancement.
struct WatchMarks: View {
    var watched = false, progress: Double?, toWatch = false
    var body: some View {
        VStack {
            HStack(spacing: 5) {
                Spacer()
                if toWatch { Badge(icon: "binoculars.fill", label: "Dans À voir") }
                if watched { Badge(icon: "checkmark", label: "Déjà vu") }
            }
            Spacer()
            if let progress { ProgressLine(value: progress) }
        }
        .padding(7)
    }
}

/// Tuile de chaîne : logo centré, nom dessous.
struct ChannelTile: View {
    let channel: Channel
    var favorite = false
    let action: () -> Void
    @Environment(Repository.self) private var repo

    var body: some View {
        Button(action: action) {
            VStack(spacing: 6) {
                RemoteImage(url: channel.logo, side: 260, mode: .fit) { Image(systemName: "tv").font(.system(size: 22, weight: .light)).foregroundStyle(Lumos.tertiary) }
                    .frame(maxWidth: .infinity, maxHeight: .infinity).padding(.horizontal, 10).padding(.top, 2)
                Text(channel.name).font(.labelMedium).foregroundStyle(Lumos.secondary).lineLimit(1)
            }
            .padding(9).frame(maxWidth: .infinity).aspectRatio(1.28, contentMode: .fit)
            .overlay(alignment: .topTrailing) { if favorite { Badge(icon: "heart.fill", label: "Favori").padding(6) } }
        }
        .buttonStyle(TileStyle()).accessibilityLabel(channel.name)
        .contentShape(.contextMenuPreview, .rect(cornerRadius: 16))
        .contextMenu { Button(favorite ? "Retirer des favoris" : "Ajouter aux favoris", systemImage: favorite ? "heart.slash" : "heart") { repo.prefs.toggleFavorite(channel.key) } }
    }
}

struct ChannelLogo: View {
    let url: String?
    var size: CGFloat = 44
    var body: some View {
        RemoteImage(url: url, side: 260, mode: .fit) { Image(systemName: "tv").font(.system(size: size * 0.42, weight: .light)).foregroundStyle(Lumos.tertiary) }
            .padding(size * 0.12).frame(width: size * 1.5, height: size).background(Lumos.glass, in: .rect(cornerRadius: size * 0.24))
    }
}

struct ProgressLine: View {
    let value: Double
    var height: CGFloat = 4
    var body: some View {
        GeometryReader { g in
            Capsule().fill(.white.opacity(0.25)).overlay(alignment: .leading) { Capsule().fill(.white).frame(width: max(0, g.size.width * min(1, value))) }
        }
        .frame(height: height).accessibilityHidden(true)
    }
}

struct LiveBadge: View {
    var body: some View {
        HStack(spacing: 7) { Circle().fill(Lumos.live).frame(width: 7, height: 7); Text("EN DIRECT").font(.labelSmall).kerning(1.6).foregroundStyle(.white) }
    }
}

/// Petit intitulé en capitales espacées.
struct Overline: View {
    let text: String
    init(_ text: String) { self.text = text }
    var body: some View { Text(text.uppercased()).font(.labelSmall).kerning(1.4).foregroundStyle(Lumos.tertiary) }
}

struct SectionTitle: View {
    let text: String
    init(_ text: String) { self.text = text }
    var body: some View { Text(text).font(.headlineSmall).lineLimit(1).accessibilityAddTraits(.isHeader) }
}

struct CenterMessage: View {
    let title: String
    var subtitle: String?
    var body: some View {
        VStack(spacing: 8) {
            Text(title).font(.displaySmall)
            if let subtitle { Text(subtitle).font(.bodyLarge).foregroundStyle(Lumos.secondary) }
        }
        .multilineTextAlignment(.center).padding(32).frame(maxWidth: .infinity, maxHeight: .infinity)
    }
}

struct Spinner: View {
    var size: CGFloat = 44
    @State private var on = false
    var body: some View {
        Circle().trim(from: 0, to: 0.8).stroke(.white, style: StrokeStyle(lineWidth: size * 0.08, lineCap: .round)).frame(width: size, height: size)
            .rotationEffect(.degrees(on ? 360 : 0)).animation(.linear(duration: 1).repeatForever(autoreverses: false), value: on)
            .onAppear { on = true }.accessibilityLabel("Chargement")
    }
}

/// Programme en cours et suivant d'une chaîne.
struct ProgrammeLines: View {
    let epg: [Programme]
    var body: some View {
        if let p = epg.first {
            VStack(alignment: .leading, spacing: 8) {
                Text(p.title).font(.titleLarge).lineLimit(2)
                HStack(spacing: 12) { Text(clock(p.start)); ProgressLine(value: p.progress()); Text(clock(p.end)) }.font(.bodySmall).foregroundStyle(Lumos.secondary)
                if epg.count > 1 { Text("Ensuite : \(epg[1].title)").font(.bodyMedium).foregroundStyle(Lumos.tertiary).lineLimit(1) }
            }
        }
    }
}

struct Field: View {
    let label: String
    @Binding var text: String
    var secret = false
    var web = false
    @FocusState private var focused: Bool

    var body: some View {
        VStack(alignment: .leading, spacing: 6) {
            Text(label).font(.labelMedium).foregroundStyle(Lumos.secondary)
            Group { if secret { SecureField("", text: $text) } else { TextField("", text: $text) } }
                .font(.titleMedium).foregroundStyle(focused ? .black : .white).tint(focused ? .black : .white)
                .keyboardType(web ? .URL : .default).textInputAutocapitalization(web || secret ? .never : nil).autocorrectionDisabled()
                .focused($focused).submitLabel(.done).accessibilityLabel(label)
                .padding(.horizontal, 16).frame(height: 48).background(focused ? Lumos.focus : Lumos.glass, in: .rect(cornerRadius: 14))
                .contentShape(.rect).onTapGesture { focused = true }
        }
    }
}

/// « 13457 » → « 13 457 ».
func formatCount(_ n: Int) -> String { n.formatted(.number.locale(Locale(identifier: "fr_FR"))) }
func clock(_ d: Date) -> String { d.formatted(.dateTime.hour(.twoDigits(amPM: .omitted)).minute(.twoDigits).locale(Locale(identifier: "fr_FR"))) }
func time(_ seconds: Double) -> String {
    let s = Int(max(0, seconds.isFinite ? seconds : 0)), h = s / 3600
    return h > 0 ? String(format: "%d:%02d:%02d", h, s % 3600 / 60, s % 60) : String(format: "%d:%02d", s / 60, s % 60)
}
/// « 8.255 » → « ★ 8,3 » ; rien si la note est absente ou nulle.
func formatRating(_ r: String?) -> String? {
    guard let v = r.flatMap({ Double($0.trimmingCharacters(in: .whitespaces).replacingOccurrences(of: ",", with: ".")) }), v > 0 else { return nil }
    return "★ " + String(format: "%.1f", locale: Locale(identifier: "fr_FR"), v)
}
func metaLine(_ parts: String?...) -> String { parts.compactMap { $0?.isEmpty == false ? $0 : nil }.joined(separator: "  ·  ") }
