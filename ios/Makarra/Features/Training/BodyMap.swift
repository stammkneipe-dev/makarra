import SwiftUI

/// Which view of the body map shows (`front` or `back`). A muscle belongs to one side.
enum BodySide: String, CaseIterable, Identifiable, Sendable {
    case front, back

    var id: String { rawValue }

    var label: LocalizedStringResource {
        switch self {
        case .front: LocalizedStringResource("bodyMap.front", defaultValue: "Vorderseite")
        case .back: LocalizedStringResource("bodyMap.back", defaultValue: "Rückseite")
        }
    }
}

/// The tapped muscles of the session builder, in tap-free taxonomy order.
struct BodyMapSelection: Equatable, Sendable {
    var side: BodySide = .front
    private(set) var muscles: Set<Muscle> = []

    var ordered: [Muscle] { Muscle.allCases.filter { muscles.contains($0) } }
    var isEmpty: Bool { muscles.isEmpty }

    func isSelected(_ muscle: Muscle) -> Bool { muscles.contains(muscle) }

    mutating func toggle(_ muscle: Muscle) {
        if muscles.contains(muscle) {
            muscles.remove(muscle)
        } else {
            muscles.insert(muscle)
        }
    }

    mutating func remove(_ muscle: Muscle) { muscles.remove(muscle) }
}

/// One drawn piece of the body, in the 200 × 400 design space of `brand/body-map`.
struct BodyPart: Equatable, Sendable {
    let rect: CGRect
    /// Corner radius in design units; half the short side is a capsule.
    let corner: CGFloat
}

/// One tappable muscle group on one side of the body map.
struct BodyGroup: Identifiable, Equatable, Sendable {
    let muscle: Muscle
    let side: BodySide
    let parts: [BodyPart]

    var id: String { "\(side.rawValue)-\(muscle.rawValue)" }

    /// Tap area: the parts' bounds, grown to the 44 pt target in the view.
    var bounds: CGRect {
        parts.dropFirst().reduce(parts[0].rect) { $0.union($1.rect) }
    }
}

/// The body map's geometry, the native drawing of `brand/body-map/front.svg` and `back.svg`.
enum BodyMapLayout {
    static let design = CGSize(width: 200, height: 400)

    static let silhouette: [BodyPart] = [
        part(82, 20, 36, 40, 18),  // head
        part(92, 58, 16, 12, 4),  // neck
        part(66, 68, 68, 120, 24),  // torso
        part(52, 82, 16, 78, 8),  // left upper arm
        part(40, 156, 14, 78, 7),  // left forearm
        part(132, 82, 16, 78, 8),  // right upper arm
        part(146, 156, 14, 78, 7),  // right forearm
        part(70, 178, 60, 26, 12),  // hips
        part(72, 196, 24, 94, 12),  // left thigh
        part(76, 286, 18, 84, 9),  // left shin
        part(104, 196, 24, 94, 12),  // right thigh
        part(106, 286, 18, 84, 9),  // right shin
    ]

    /// At accessibility text sizes the figure cannot grow with the text; a checklist replaces it.
    static func usesChecklist(_ size: DynamicTypeSize) -> Bool { size.isAccessibilitySize }

    static func groups(on side: BodySide) -> [BodyGroup] {
        switch side {
        case .front:
            return [
                group(.shoulders, side: side, [part(56, 78, 20, 18, 9), part(124, 78, 20, 18, 9)]),
                group(.chest, side: side, [part(80, 92, 18, 20, 9), part(102, 92, 18, 20, 9)]),
                group(.biceps, side: side, [part(54, 100, 12, 24, 6), part(134, 100, 12, 24, 6)]),
                group(.forearms, side: side, [part(42, 166, 10, 40, 5), part(148, 166, 10, 40, 5)]),
                group(.abs, side: side, [part(88, 118, 24, 52, 8)]),
                group(.quads, side: side, [part(76, 210, 20, 55, 10), part(104, 210, 20, 55, 10)]),
                group(.calves, side: side, [part(80, 300, 14, 45, 7), part(106, 300, 14, 45, 7)]),
            ]
        case .back:
            return [
                group(.shoulders, side: side, [part(56, 78, 20, 18, 9), part(124, 78, 20, 18, 9)]),
                group(.back, side: side, [part(76, 92, 22, 56, 10), part(102, 92, 22, 56, 10)]),
                group(.triceps, side: side, [part(54, 100, 12, 24, 6), part(134, 100, 12, 24, 6)]),
                group(.forearms, side: side, [part(42, 166, 10, 40, 5), part(148, 166, 10, 40, 5)]),
                group(.glutes, side: side, [part(80, 182, 20, 20, 10), part(100, 182, 20, 20, 10)]),
                group(.hamstrings, side: side, [part(76, 210, 20, 55, 10), part(104, 210, 20, 55, 10)]),
                group(.calves, side: side, [part(80, 300, 14, 45, 7), part(106, 300, 14, 45, 7)]),
            ]
        }
    }

    private static func part(_ x: CGFloat, _ y: CGFloat, _ width: CGFloat, _ height: CGFloat, _ corner: CGFloat) -> BodyPart {
        BodyPart(rect: CGRect(x: x, y: y, width: width, height: height), corner: corner)
    }

    private static func group(_ muscle: Muscle, side: BodySide, _ parts: [BodyPart]) -> BodyGroup {
        BodyGroup(muscle: muscle, side: side, parts: parts)
    }
}

/// The tappable front and back figure. At accessibility text sizes the figure becomes a checklist:
/// the drawing cannot grow with the text, the list can, and VoiceOver reads the same labels.
struct BodyMapView: View {
    @Binding var selection: BodyMapSelection
    @Environment(\.dynamicTypeSize) private var dynamicTypeSize

    var body: some View {
        VStack(spacing: Theme.Space.cardGap) {
            if BodyMapLayout.usesChecklist(dynamicTypeSize) {
                checklist
            } else {
                Picker("Körperansicht", selection: $selection.side) {
                    ForEach(BodySide.allCases) { side in
                        Text(side.label).tag(side)
                    }
                }
                .pickerStyle(.segmented)
                figure
            }
            selectedChips
        }
    }

    private var figure: some View {
        GeometryReader { proxy in
            let scale = min(proxy.size.width / BodyMapLayout.design.width, proxy.size.height / BodyMapLayout.design.height)
            let origin = CGPoint(
                x: (proxy.size.width - BodyMapLayout.design.width * scale) / 2,
                y: (proxy.size.height - BodyMapLayout.design.height * scale) / 2
            )
            ZStack(alignment: .topLeading) {
                ForEach(Array(BodyMapLayout.silhouette.enumerated()), id: \.offset) { _, part in
                    shape(part)
                        .fill(Color.ink.opacity(0.10))
                        .frame(width: part.rect.width * scale, height: part.rect.height * scale)
                        .offset(x: origin.x + part.rect.minX * scale, y: origin.y + part.rect.minY * scale)
                        .accessibilityHidden(true)
                }
                ForEach(BodyMapLayout.groups(on: selection.side)) { group in
                    groupButton(group, scale: scale, origin: origin)
                        .allowsHitTesting(false)
                }
            }
            .frame(width: proxy.size.width, height: proxy.size.height, alignment: .topLeading)
            .contentShape(.rect)
            // Overlapping 44 pt targets would make one group win another's center; a tap picks the
            // nearest group instead. The buttons above keep their labels for VoiceOver.
            .gesture(SpatialTapGesture().onEnded { value in
                let groups = BodyMapLayout.groups(on: selection.side)
                let nearest = groups.min { left, right in
                    distance(from: left, to: value.location, scale: scale, origin: origin)
                        < distance(from: right, to: value.location, scale: scale, origin: origin)
                }
                if let nearest { selection.toggle(nearest.muscle) }
            })
        }
        .frame(height: 320)
        .accessibilityElement(children: .contain)
        .accessibilityLabel("Körperkarte")
    }

    private func groupButton(_ group: BodyGroup, scale: CGFloat, origin: CGPoint) -> some View {
        let selected = selection.isSelected(group.muscle)
        let bounds = group.bounds
        let width = max(bounds.width * scale, 44)
        let height = max(bounds.height * scale, 44)
        return Button {
            selection.toggle(group.muscle)
        } label: {
            ZStack(alignment: .topLeading) {
                ForEach(Array(group.parts.enumerated()), id: \.offset) { _, part in
                    shape(part)
                        .fill(selected ? Color.kraft : Color.ink.opacity(0.28))
                        .frame(width: part.rect.width * scale, height: part.rect.height * scale)
                        .overlay {
                            shape(part).stroke(selected ? Color.kraftFill : Color.ink.opacity(0.35), lineWidth: 1)
                        }
                        .offset(
                            x: part.rect.minX * scale + (width - bounds.width * scale) / 2 - bounds.minX * scale,
                            y: part.rect.minY * scale + (height - bounds.height * scale) / 2 - bounds.minY * scale
                        )
                }
            }
            .frame(width: width, height: height)
            .contentShape(.rect)
        }
        .buttonStyle(.plain)
        .offset(
            x: origin.x + bounds.midX * scale - width / 2,
            y: origin.y + bounds.midY * scale - height / 2
        )
        .accessibilityLabel(Text(group.muscle.label))
        .accessibilityValue(selected ? Text("ausgewählt") : Text("nicht ausgewählt"))
        .accessibilityHint("Doppeltippen, um die Muskelgruppe umzuschalten")
        .accessibilityAddTraits(selected ? [.isButton, .isSelected] : .isButton)
        .accessibilityIdentifier("body-map-\(group.muscle.rawValue)")
    }

    private func distance(from group: BodyGroup, to point: CGPoint, scale: CGFloat, origin: CGPoint) -> CGFloat {
        let center = CGPoint(x: origin.x + group.bounds.midX * scale, y: origin.y + group.bounds.midY * scale)
        return (point.x - center.x) * (point.x - center.x) + (point.y - center.y) * (point.y - center.y)
    }

    private func shape(_ part: BodyPart) -> RoundedRectangle {
        RoundedRectangle(cornerRadius: part.corner, style: .continuous)
    }

    private var checklist: some View {
        VStack(spacing: Theme.Space.row) {
            ForEach(Muscle.allCases, id: \.self) { muscle in
                Button {
                    selection.toggle(muscle)
                } label: {
                    HStack {
                        Text(muscle.label)
                            .typeRole(.body)
                            .foregroundStyle(Color.ink)
                        Spacer()
                        Image(systemName: selection.isSelected(muscle) ? "checkmark.circle.fill" : "circle")
                            .foregroundStyle(selection.isSelected(muscle) ? Color.kraft : Color.inkTertiary)
                            .accessibilityHidden(true)
                    }
                    .frame(minHeight: 44)
                    .contentShape(.rect)
                }
                .buttonStyle(.plain)
                .accessibilityLabel(Text(muscle.label))
                .accessibilityValue(selection.isSelected(muscle) ? Text("ausgewählt") : Text("nicht ausgewählt"))
                .accessibilityAddTraits(selection.isSelected(muscle) ? [.isButton, .isSelected] : .isButton)
                .accessibilityIdentifier("body-map-\(muscle.rawValue)")
            }
        }
    }

    @ViewBuilder private var selectedChips: some View {
        if !selection.isEmpty {
            ScrollView(.horizontal, showsIndicators: false) {
                HStack(spacing: Theme.Space.row) {
                    ForEach(selection.ordered, id: \.self) { muscle in
                        Button {
                            selection.remove(muscle)
                        } label: {
                            HStack(spacing: Theme.Space.unit) {
                                Text(muscle.label)
                                Image(systemName: "xmark")
                                    .accessibilityHidden(true)
                            }
                            .typeRole(.caption)
                            .padding(.horizontal, Theme.Space.row)
                            .padding(.vertical, Theme.Space.unit)
                            .background(Color.kraft.opacity(0.15), in: .capsule)
                        }
                        .buttonStyle(.plain)
                        .accessibilityLabel(Text(String(localized: "\(String(localized: muscle.label)) entfernen")))
                    }
                }
            }
        }
    }
}
