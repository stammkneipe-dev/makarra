import SwiftUI

/// The Gold layout. `GoldStyle.current` is the one the app ships; a new look is a new case.
enum GoldStyle: String, CaseIterable, Sendable {
    /// Centred: a short gold hairline, the set as the only larger element, exercise and date tiny below.
    case hairline

    static let current = GoldStyle.hairline
}

/// The parts the layout shows, already formatted.
struct GoldLines {
    let exercise: String
    let set: String?
    let date: String

    init(stats: WorkoutShareStats, exercise chosen: String?) {
        let featured = stats.featured(chosen)
        exercise = featured?.name ?? String(localized: "Training")
        set = featured.map { ShareStats.set($0.best) }
        date = ShareStats.date(stats.date)
    }
}

/// Quiet and centred: gold marks the set and the date, the exercise is white, the rest is air.
struct GoldHairlineLayout: View {
    let lines: GoldLines
    let font: GoldFont
    let ink: GoldInk

    var body: some View {
        VStack(spacing: 0) {
            GoldHairline(ink: ink, width: 120)
                .padding(.bottom, 34)
            if let set = lines.set {
                GoldText(text: set.uppercased(), type: GoldType(font, size: 72, weight: .light), fill: .rich, ink: ink, tracking: 1)
                    .padding(.bottom, 26)
            }
            GoldText(text: lines.exercise.uppercased(), type: GoldType(font, size: 24, weight: .medium), fill: .white(opacity: 0.95), ink: ink, tracking: 6)
                .padding(.bottom, 12)
            GoldText(text: lines.date.uppercased(), type: GoldType(font, size: 20, weight: .medium), fill: .rich, ink: ink, tracking: 5)
        }
    }
}
