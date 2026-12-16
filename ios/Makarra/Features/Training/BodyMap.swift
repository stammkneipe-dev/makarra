import SwiftUI

struct BodyMapSelection: Equatable, Sendable {
    private(set) var muscles: Set<Muscle> = []

    var ordered: [Muscle] { Muscle.allCases.filter { muscles.contains($0) } }
    var isEmpty: Bool { muscles.isEmpty }

    func isSelected(_ muscle: Muscle) -> Bool { muscles.contains(muscle) }

    mutating func toggle(_ muscle: Muscle) {
        if !muscles.insert(muscle).inserted { remove(muscle) }
    }

    mutating func remove(_ muscle: Muscle) { muscles.remove(muscle) }
}

struct BodyMapView: View {
    @Binding var selection: BodyMapSelection
    @Environment(\.dynamicTypeSize) private var typeSize
    @Environment(\.accessibilityReduceMotion) private var reduceMotion

    private let art = BodyMapArt.shared
    private let groups: [Muscle] = [
        .chest, .back, .shoulders, .biceps, .triceps, .forearms,
        .abs, .glutes, .calves,
    ]

    var body: some View {
        VStack(spacing: Theme.Space.cardPad) {
            Text(typeSize.isAccessibilitySize ? "Wähle deine Muskeln." : "Tippe auf Muskeln oder Namen.")
                .typeRole(.callout)
                .foregroundStyle(Color.inkSecondary)
                .multilineTextAlignment(.center)
                .accessibilityIdentifier("body-map-hint")
            if !art.regions.isEmpty && !typeSize.isAccessibilitySize {
                VStack(spacing: Theme.Space.row) {
                    figure.accessibilityHidden(true)
                    HStack(spacing: 0) {
                        Text(LocalizedStringResource("bodyMap.front", defaultValue: "Vorderseite"))
                            .frame(maxWidth: .infinity)
                        Text(LocalizedStringResource("bodyMap.back", defaultValue: "Rückseite"))
                            .frame(maxWidth: .infinity)
                    }
                    .typeRole(.footnote)
                    .foregroundStyle(Color.inkSecondary)
                }
                .frame(maxWidth: 320)
            }
            if typeSize <= .large {
                VStack(spacing: Theme.Space.row) {
                    LazyVGrid(columns: Array(repeating: GridItem(), count: 3), spacing: Theme.Space.row) {
                        ForEach(groups, id: \.self) { chip($0) }
                    }
                    HStack(spacing: Theme.Space.row) {
                        chip(.quads)
                        chip(.hamstrings)
                    }
                }
            } else {
                let columns = Array(repeating: GridItem(), count: typeSize.isAccessibilitySize ? 1 : 2)
                LazyVGrid(columns: columns, spacing: Theme.Space.row) {
                    ForEach(groups + [.quads, .hamstrings], id: \.self) { chip($0) }
                }
            }
        }
        .sensoryFeedback(.selection, trigger: selection)
    }

    private var figure: some View {
        GeometryReader { proxy in
            let scale = proxy.size.width / BodyMapArt.width
            let transform = CGAffineTransform(scaleX: scale, y: scale)
            ZStack {
                art.outline.applying(transform).fill(Color.ink.opacity(0.27), style: FillStyle(eoFill: true))
                art.shading.applying(transform).fill(Color.ink.opacity(0.19))
                ForEach(art.regions) { region in
                    let active = selection.isSelected(region.muscle)
                    let path = region.path.applying(transform)
                    path.fill((active ? Color.kraft : Color.inkSecondary).gradient)
                        .stroke(Color.paper, style: StrokeStyle(lineWidth: 1.1, lineJoin: .round))
                        .overlay {
                            path.stroke(Color.kraftInk.opacity(active ? 1 : 0), style: StrokeStyle(lineWidth: 0.45, lineJoin: .round))
                        }
                        .animation(reduceMotion ? nil : .easeOut(duration: 0.18), value: active)
                }
            }
            .frame(width: proxy.size.width, height: proxy.size.height)
            .contentShape(.rect)
            .onTapGesture { location in
                let point = CGPoint(x: location.x / scale, y: location.y / scale)
                if let muscle = art.muscle(at: point, scale: scale) { selection.toggle(muscle) }
            }
        }
        .aspectRatio(BodyMapArt.width / BodyMapArt.height, contentMode: .fit)
    }

    private func chip(_ muscle: Muscle) -> some View {
        let active = selection.isSelected(muscle)
        return Button {
            selection.toggle(muscle)
        } label: {
            HStack(spacing: Theme.Space.unit) {
                if active {
                    Image(systemName: "checkmark")
                        .font(.footnote.bold())
                        .accessibilityHidden(true)
                }
                Text(muscle.label)
                    .typeRole(.subhead)
                    .fixedSize(horizontal: false, vertical: true)
            }
            .foregroundStyle(active ? Color.kraftInk : Color.ink)
            .padding(.horizontal, Theme.Space.unit)
            .padding(.vertical, Theme.Space.unit)
            .frame(maxWidth: .infinity, minHeight: 44)
            .background(active ? Color.kraftSoft : Color.surface, in: .rect(cornerRadius: Theme.Radius.control))
            .overlay {
                RoundedRectangle(cornerRadius: Theme.Radius.control)
                    .strokeBorder(active ? Color.kraftInk : Color.hairline)
            }
            .contentShape(.rect)
        }
        .buttonStyle(.plain)
        .accessibilityAddTraits(active ? .isSelected : [])
        .accessibilityHint("Doppeltippen, um die Muskelgruppe umzuschalten")
        .accessibilityIdentifier("body-map-\(muscle.rawValue)")
    }
}
