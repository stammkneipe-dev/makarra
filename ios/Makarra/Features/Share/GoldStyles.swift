import SwiftUI

/// The Gold layouts. `GoldStyle.current` is the one the app ships; the others stay for comparison.
/// All of them are small and quiet: gold marks one thing, the rest is white or air.
enum GoldStyle: String, CaseIterable, Sendable {
    /// One line at the bottom left: the exercise in white caps, the set in brushed gold, the date below.
    case line
    /// Centred: a short gold hairline, the set as the only larger element, exercise and date tiny below.
    case hairline
    /// White text, left aligned; a thin gold underline under the set is the only gold.
    case signature

    static let current = GoldStyle.line

    var alignment: HorizontalAlignment {
        switch self {
        case .line, .signature: .leading
        case .hairline: .center
        }
    }
}

/// The parts every layout shows, already formatted.
struct GoldLines {
    let exercise: String
    let set: String?
    let date: String

    init(stats: WorkoutShareStats, exercise chosen: String?) {
        let featured = stats.featured(chosen)
        exercise = featured?.name ?? "Training"
        set = featured.map { ShareStats.set($0.best) }
        date = ShareStats.date(stats.date)
    }
}

struct GoldLine: View {
    let lines: GoldLines
    let font: GoldFont
    let ink: GoldInk

    var body: some View {
        let type = GoldType(font, size: 34, weight: .semibold)
        VStack(alignment: .leading, spacing: 14) {
            HStack(spacing: 18) {
                GoldText(text: lines.exercise.uppercased(), type: type, fill: .white(opacity: 0.95), ink: ink, tracking: 4)
                if let set = lines.set {
                    GoldText(text: "·", type: type, fill: .flat, ink: ink)
                    GoldText(text: set.uppercased(), type: type, fill: .brushed, ink: ink, tracking: 2)
                }
            }
            GoldText(text: lines.date.uppercased(), type: GoldType(font, size: 20, weight: .medium), fill: .white(opacity: 0.7), ink: ink, tracking: 4)
        }
        .fixedSize()
    }
}

struct GoldHairlineLayout: View {
    let lines: GoldLines
    let font: GoldFont
    let ink: GoldInk

    var body: some View {
        VStack(spacing: 0) {
            GoldHairline(ink: ink, width: 120)
                .padding(.bottom, 34)
            if let set = lines.set {
                GoldText(text: set.uppercased(), type: GoldType(font, size: 72, weight: .light), fill: .rich, ink: ink, tracking: 1, lifted: true)
                    .padding(.bottom, 26)
            }
            GoldText(text: lines.exercise.uppercased(), type: GoldType(font, size: 24, weight: .medium), fill: .white(opacity: 0.95), ink: ink, tracking: 6, lifted: true)
                .padding(.bottom, 12)
            GoldText(text: lines.date.uppercased(), type: GoldType(font, size: 20, weight: .medium), fill: .rich, ink: ink, tracking: 5, lifted: true)
        }
    }
}

struct GoldSignature: View {
    let lines: GoldLines
    let ink: GoldInk

    var body: some View {
        VStack(alignment: .leading, spacing: 0) {
            GoldText(text: lines.exercise, type: GoldType(sans: 30, weight: .medium), fill: .white(opacity: 0.9), ink: ink)
                .padding(.bottom, 6)
            if let set = lines.set {
                let type = GoldType(sans: 64, weight: .regular)
                GoldText(text: set, type: type, fill: .white(opacity: 1), ink: ink, tracking: -0.5)
                    .padding(.bottom, 14)
                    .overlay(alignment: .bottomLeading) { GoldHairline(ink: ink, width: nil, height: 2) }
                    .fixedSize()
                    .padding(.bottom, 22)
            }
            GoldText(text: lines.date, type: GoldType(sans: 22, weight: .regular), fill: .white(opacity: 0.65), ink: ink)
        }
    }
}
