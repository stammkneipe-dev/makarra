import SwiftUI

/// The plates per side under a barbell set's weight (ADR-029, #275, #314): the bar drawn
/// with colored plates next to a small secondary caption that names the unit and the
/// reference. `nearest` prefixes ≈ and appends the signed difference against the total
/// load; `noPlates` shows nothing. The graphic is decoration only — never color-only:
/// the kg text and the spoken label carry it. When the caption and the bar no longer fit
/// side by side, the caption moves under the bar and finally stands alone.
struct PlatesLine: View {
    let result: PlatesPerSide
    let settings: PlateSettings
    /// Plate stack height; the set row uses the compact size, the adjuster the large one.
    var height: CGFloat = 18
    /// Widest the drawn bar may grow; plates thin out past it instead of clipping the row.
    var maxWidth: CGFloat = 120
    @Environment(\.dynamicTypeSize) private var dynamicTypeSize

    var body: some View {
        if let text = PlateHint.text(result) {
            Group {
                // At accessibility sizes the words are the information; the drawing would only
                // squeeze them.
                if dynamicTypeSize.isAccessibilitySize {
                    caption(text)
                } else {
                    ViewThatFits(in: .horizontal) {
                        HStack(alignment: .center, spacing: Theme.Space.row) {
                            bar
                            caption(text)
                        }
                        VStack(alignment: .leading, spacing: Theme.Space.row) {
                            bar
                            caption(text)
                        }
                        caption(text)
                    }
                }
            }
            .accessibilityElement(children: .ignore)
            .accessibilityLabel(text.spoken)
        }
    }

    private var bar: some View {
        PlateBar(perSide: PlateHint.perSide(result), settings: settings, height: height, maxWidth: maxWidth)
    }

    private func caption(_ text: PlateHint.Words) -> some View {
        Text(verbatim: text.visible)
            .typeRole(.footnote)
            .foregroundStyle(Color.ink)
            .fixedSize(horizontal: false, vertical: true)
            .accessibilityRepresentation { EmptyView() }
            .accessibilityHidden(true)
    }
}

/// A loaded barbell seen from the side: sleeve stubs at both ends, the shaft in the
/// middle, and the plates mirrored — heaviest innermost, like a real loaded bar.
/// Height scales with the plate; many small plates thin out to `maxWidth` instead of
/// clipping narrow rows. Pure drawing, no animation on change (Reduce Motion safe).
struct PlateBar: View {
    let perSide: [Double]
    let settings: PlateSettings
    let height: CGFloat
    var maxWidth: CGFloat = 120

    private var plateWidth: CGFloat {
        let count = perSide.count * 2
        guard count > 0 else { return height * 0.34 }
        // Shaft + two stubs + the 1pt gaps between neighbours.
        let fixed: CGFloat = 18 + 16 + CGFloat(count + 3)
        return min(height * 0.34, max(2, (maxWidth - fixed) / CGFloat(count)))
    }

    var body: some View {
        HStack(alignment: .center, spacing: 1) {
            stub
            ForEach(Array(perSide.reversed().enumerated()), id: \.offset) { _, plate in
                plateView(plate)
            }
            RoundedRectangle(cornerRadius: 1.5)
                .fill(Color.stahl)
                .frame(width: 18, height: max(3, height * 0.22))
            ForEach(Array(perSide.enumerated()), id: \.offset) { _, plate in
                plateView(plate)
            }
            stub
        }
        .accessibilityHidden(true)
    }

    private var stub: some View {
        RoundedRectangle(cornerRadius: 1.5)
            .fill(Color.stahl)
            .frame(width: 8, height: max(3, height * 0.18))
    }

    private func plateView(_ plate: Double) -> some View {
        RoundedRectangle(cornerRadius: 1.5)
            .fill(PlateStyle.color(for: plate, settings: settings))
            .overlay {
                RoundedRectangle(cornerRadius: 1.5)
                    .strokeBorder(Color.inkTertiary, lineWidth: 1)
            }
            .frame(width: plateWidth, height: height * PlateStyle.heightFraction(for: plate))
    }
}

/// The fixed plate palette (ADR-029), tokens in Shared/Colors.xcassets; the
/// standard mapping is IWF/IPF (25/2.5 red, 20 blue, 15 yellow, 10 green, 5 white, 1.25 silver).
/// The palette names in the settings UI (ADR-029); swatches never stand alone.
enum PlateColorName {
    static func name(forKey key: String) -> String {
        switch key {
        case "blue": return String(localized: "Blau")
        case "yellow": return String(localized: "Gelb")
        case "green": return String(localized: "Grün")
        case "white": return String(localized: "Weiß")
        case "black": return String(localized: "Schwarz")
        case "silver": return String(localized: "Silber")
        case "orange": return String(localized: "Orange")
        case "purple": return String(localized: "Lila")
        default: return String(localized: "Rot")
        }
    }
}

enum PlateStyle {
    static func color(for plateKg: Double, settings: PlateSettings) -> Color {
        color(forKey: settings.colorKey(for: plateKg))
    }

    static func color(forKey key: String) -> Color {
        switch key {
        case "blue": return .plateBlue
        case "yellow": return .plateYellow
        case "green": return .plateGreen
        case "white": return .plateWhite
        case "black": return .plateBlack
        case "silver": return .plateSilver
        case "orange": return .plateOrange
        case "purple": return .platePurple
        default: return .plateRed
        }
    }

    static func heightFraction(for plateKg: Double) -> CGFloat {
        switch plateKg {
        case 25: return 1
        case 20: return 0.88
        case 15: return 0.74
        case 10: return 0.6
        case 5: return 0.46
        case 2.5: return 0.34
        default: return 0.26
        }
    }
}

/// The visible caption and its spoken form; pure, so the tests pin the words.
enum PlateHint {
    struct Words: Equatable {
        let visible: String
        let spoken: String
    }

    /// The plates to draw; empty for `belowBar` and the empty bar (sleeve only).
    static func perSide(_ result: PlatesPerSide) -> [Double] {
        switch result {
        case .exact(let perSide), .nearest(let perSide, _, _): return perSide
        case .belowBar, .noPlates: return []
        }
    }

    static func text(_ result: PlatesPerSide) -> Words? {
        switch result {
        case .exact(let perSide):
            return perSide.isEmpty ? barOnly : list(perSide)
        case .nearest(let perSide, let loadKg, let deltaKg):
            if perSide.isEmpty {
                return Words(
                    visible: "≈ \(String(localized: "nur Stange")) · \(loadDelta(deltaKg))",
                    spoken: "≈ \(String(localized: "nur Stange")). \(spokenLoad(loadKg, deltaKg))"
                )
            }
            return list(perSide, prefix: "≈ ", loadKg: loadKg, deltaKg: deltaKg)
        case .belowBar:
            return barOnly
        case .noPlates:
            return nil
        }
    }

    private static func list(
        _ perSide: [Double], prefix: String = "",
        loadKg: Double? = nil, deltaKg: Double? = nil
    ) -> Words {
        let joined = perSide.map { WeightInput.text(for: $0) }.joined(separator: " + ")
        var visible = "\(prefix)\(joined) kg \(String(localized: "pro Seite"))"
        var spoken = "\(String(localized: "pro Seite")) \(spokenList(perSide)) \(String(localized: "Kilogramm"))."
        if let loadKg, let deltaKg {
            visible += " · \(loadDelta(deltaKg))"
            spoken += " \(spokenLoad(loadKg, deltaKg))"
        }
        return Words(visible: visible, spoken: spoken)
    }

    /// The signed difference always names the total load, so "−2,5 kg" next to per-side
    /// plates cannot be read as a plate.
    private static func loadDelta(_ deltaKg: Double) -> String {
        "\(String(localized: "Last")) \(signed(deltaKg)) kg"
    }

    private static var barOnly: Words {
        let text = String(localized: "nur Stange")
        return Words(visible: text, spoken: text)
    }

    /// "20, 10 und 2,5" — commas between, "und" before the last.
    private static func spokenList(_ perSide: [Double]) -> String {
        let values = perSide.map { WeightInput.text(for: $0) }
        guard values.count > 1 else { return values.first ?? "" }
        return values.dropLast().joined(separator: ", ") + " " + String(localized: "und") + " " + (values.last ?? "")
    }

    private static func spokenLoad(_ loadKg: Double, _ deltaKg: Double) -> String {
        let word = deltaKg >= 0 ? String(localized: "plus") : String(localized: "minus")
        return "\(String(localized: "nächstes Gewicht")) \(WeightInput.text(for: loadKg)) \(String(localized: "Kilogramm")), \(word) \(WeightInput.text(for: abs(deltaKg))) Kilogramm."
    }

    private static func signed(_ deltaKg: Double) -> String {
        deltaKg >= 0
            ? "+\(WeightInput.text(for: deltaKg))"
            : "−\(WeightInput.text(for: -deltaKg))"
    }
}
