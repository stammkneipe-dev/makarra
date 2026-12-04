import SwiftUI

/// The Gold layouts. `GoldStyle.current` is the one the app ships; the others stay for comparison.
enum GoldStyle: String, CaseIterable, Sendable {
    /// Centred, the exercise in black caps over a gold rule with an ornament.
    case medal
    /// A dark plate with a fine gold border at the bottom, left aligned.
    case plaque
    /// The weight of the best set as a big number, exercise and date small around it.
    case monogram

    static let current = GoldStyle.medal
}

/// The parts every layout shows, already formatted.
struct GoldLines {
    let exercise: String
    let set: String?
    let weight: String?
    let reps: String?
    let date: String

    init(stats: WorkoutShareStats, exercise chosen: String?) {
        let featured = stats.featured(chosen)
        exercise = featured?.name ?? "Training"
        set = featured.map { ShareStats.set($0.best) }
        weight = featured.map { $0.best.weightKg.formatted(.number.precision(.fractionLength(0...1)).locale(ShareStats.locale)) }
        reps = featured.map { "× \($0.best.reps)" }
        date = ShareStats.date(stats.date)
    }
}

struct GoldMedal: View {
    let lines: GoldLines
    let font: String?
    let ink: GoldInk

    var body: some View {
        VStack(spacing: 22) {
            GoldText(text: lines.exercise.uppercased(), type: GoldType(font, size: 124, weight: .black), ink: ink, tracking: 2, hero: true)
            if let set = lines.set {
                GoldText(text: set.uppercased(), type: GoldType(font, size: 84, weight: .bold), ink: ink, tracking: 1)
            }
            GoldRule(ink: ink, width: 560)
                .padding(.vertical, 6)
            GoldText(text: lines.date.uppercased(), type: GoldType(font, size: 30, weight: .bold), ink: ink, tracking: 7)
        }
        .multilineTextAlignment(.center)
    }
}

struct GoldPlaque: View {
    let lines: GoldLines
    let font: String?
    let ink: GoldInk

    var body: some View {
        VStack(alignment: .leading, spacing: 18) {
            GoldText(text: lines.date.uppercased(), type: GoldType(font, size: 28, weight: .bold), ink: ink, tracking: 6)
            GoldText(text: lines.exercise.uppercased(), type: GoldType(font, size: 92, weight: .black), ink: ink, tracking: 1)
            GoldRule(ink: ink, width: 220, ornament: false)
                .padding(.vertical, 4)
            if let set = lines.set {
                GoldText(text: set.uppercased(), type: GoldType(font, size: 112, weight: .black), ink: ink, hero: true)
            }
        }
        .frame(maxWidth: .infinity, alignment: .leading)
        .padding(.horizontal, 64)
        .padding(.top, 60)
        .padding(.bottom, 40)
        .background { if ink == .gold { GoldPlate() } }
    }
}

struct GoldMonogram: View {
    let lines: GoldLines
    let font: String?
    let ink: GoldInk

    var body: some View {
        VStack(spacing: 8) {
            GoldText(text: lines.exercise.uppercased(), type: GoldType(font, size: 52, weight: .black), ink: ink, tracking: 8)
            if let weight = lines.weight, let reps = lines.reps {
                GoldText(text: weight, type: GoldType(font, size: 360, weight: .black), ink: ink, hero: true)
                    .padding(.vertical, -40)
                GoldText(text: "KG \(reps)", type: GoldType(font, size: 64, weight: .bold), ink: ink, tracking: 6)
            }
            GoldRule(ink: ink, width: 360)
                .padding(.vertical, 18)
            GoldText(text: lines.date.uppercased(), type: GoldType(font, size: 28, weight: .bold), ink: ink, tracking: 7)
        }
    }
}

/// A hairline that fades out at both ends, with a small diamond in the middle.
struct GoldRule: View {
    let ink: GoldInk
    let width: CGFloat
    var ornament = true

    var body: some View {
        HStack(spacing: 14) {
            line(.trailing)
            if ornament {
                Rectangle()
                    .fill(fill)
                    .frame(width: 16, height: 16)
                    .overlay { Rectangle().strokeBorder(stroke, lineWidth: 1) }
                    .rotationEffect(.degrees(45))
                    .frame(width: 24, height: 24)
                line(.leading)
            }
        }
        .frame(width: width)
        .shadow(color: ink == .gold ? GoldPalette.shadow.opacity(0.6) : .clear, radius: 3, x: 0, y: 2)
    }

    private func line(_ solid: UnitPoint) -> some View {
        Rectangle()
            .fill(ink == .mask ? AnyShapeStyle(Color.white) : AnyShapeStyle(LinearGradient(
                colors: [GoldPalette.gold.opacity(0), GoldPalette.gold, GoldPalette.light],
                startPoint: solid == .trailing ? .leading : .trailing,
                endPoint: solid
            )))
            .frame(height: 3)
            .overlay(alignment: .bottom) { if ink == .gold { Rectangle().fill(GoldPalette.bronze.opacity(0.7)).frame(height: 1) } }
    }

    private var fill: AnyShapeStyle {
        ink == .mask ? AnyShapeStyle(Color.white) : AnyShapeStyle(LinearGradient(colors: [GoldPalette.light, GoldPalette.gold, GoldPalette.deep], startPoint: .topLeading, endPoint: .bottomTrailing))
    }

    private var stroke: Color { ink == .mask ? .white : GoldPalette.bronze }
}

/// Dark, warm, translucent; a fine gold border and a hairline inside it.
struct GoldPlate: View {
    var body: some View {
        let shape = RoundedRectangle(cornerRadius: 20, style: .continuous)
        shape
            .fill(LinearGradient(
                colors: [Color(red: 0.10, green: 0.07, blue: 0.03).opacity(0.78), Color(red: 0.04, green: 0.03, blue: 0.01).opacity(0.86)],
                startPoint: .top,
                endPoint: .bottom
            ))
            .overlay {
                shape.strokeBorder(LinearGradient(colors: [GoldPalette.light, GoldPalette.gold, GoldPalette.deep, GoldPalette.gold], startPoint: .topLeading, endPoint: .bottomTrailing), lineWidth: 2.5)
            }
            .overlay {
                RoundedRectangle(cornerRadius: 12, style: .continuous)
                    .strokeBorder(GoldPalette.gold.opacity(0.45), lineWidth: 1)
                    .padding(12)
            }
            .shadow(color: GoldPalette.shadow.opacity(0.6), radius: 30, x: 0, y: 14)
    }
}
