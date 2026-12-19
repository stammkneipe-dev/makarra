import SwiftUI

/// The stats block of one style, in fixed export sizes (points equal pixels at scale 1).
struct StatsOverlay: View {
    let style: ShareStyle
    let stats: WorkoutShareStats
    let tint: OverlayTint
    /// The exercise Minimal shows; nil picks the one with the most volume.
    var exercise: String?

    var body: some View {
        VStack(alignment: .leading, spacing: 20) {
            switch style {
            case .minimal: MinimalStats(stats: stats, exercise: stats.featured(exercise))
            case .exercises: ExerciseStats(top: stats.top)
            case .record: RecordStats(records: stats.records)
            case .week: if let week = stats.week { WeekStats(week: week, tint: tint) }
            // ShareCanvas draws Gold with GoldOverlay instead.
            case .gold: EmptyView()
            }
        }
        .foregroundStyle(tint.color)
        .overlayShadow(tint)
        .frame(maxWidth: .infinity, alignment: .leading)
    }
}

enum OverlayFont {
    static let caption = Font.system(size: 30, weight: .semibold)
    static let value = Font.system(size: 64, weight: .heavy, design: .rounded).monospacedDigit()
    static let line = Font.system(size: 44, weight: .bold)
    static let lineValue = Font.system(size: 44, weight: .semibold, design: .rounded).monospacedDigit()
    static let headline = Font.system(size: 52, weight: .heavy)
}

/// One exercise and its heaviest set, then date, duration and the weight moved, smaller.
private struct MinimalStats: View {
    let stats: WorkoutShareStats
    let exercise: WorkoutShareStats.TopExercise?

    var body: some View {
        if let exercise {
            VStack(alignment: .leading, spacing: 4) {
                Text(exercise.name)
                    .font(OverlayFont.headline)
                    .lineLimit(1)
                    .minimumScaleFactor(0.6)
                Text(ShareStats.set(exercise.best))
                    .font(OverlayFont.value)
                    .lineLimit(1)
                    .minimumScaleFactor(0.6)
            }
        }
        VStack(alignment: .leading, spacing: 4) {
            Text(ShareStats.date(stats.date))
            Text(ShareStats.details(durationSeconds: stats.durationSeconds, movedKg: stats.volumeKg))
                .monospacedDigit()
        }
        .font(OverlayFont.caption)
        .lineLimit(1)
        .minimumScaleFactor(0.6)
        .opacity(0.9)
    }
}

private struct ExerciseStats: View {
    let top: [WorkoutShareStats.TopExercise]

    var body: some View {
        ForEach(top) { exercise in
            VStack(alignment: .leading, spacing: 2) {
                Text(exercise.name)
                    .font(OverlayFont.line)
                    .lineLimit(1)
                    .minimumScaleFactor(0.6)
                Text(ShareStats.set(exercise.best))
                    .font(OverlayFont.lineValue)
                    .opacity(0.9)
            }
        }
    }
}

private struct RecordStats: View {
    let records: [WorkoutShareStats.Record]

    var body: some View {
        Label(
            records.contains(where: \.bounded)
                ? String(localized: "Neuer Rekord (letzte 100 Einheiten)")
                : String(localized: "Neuer Rekord"),
            systemImage: "trophy.fill"
        )
        .font(OverlayFont.headline)
        .labelStyle(.titleAndIcon)
        ForEach(records.prefix(ShareStats.topLimit)) { record in
            VStack(alignment: .leading, spacing: 2) {
                Text(record.name)
                    .font(OverlayFont.line)
                    .lineLimit(1)
                    .minimumScaleFactor(0.6)
                Text("\(ShareStats.set(record.set))  (vorher \(ShareStats.set(record.previous)))")
                    .font(OverlayFont.lineValue)
                    .lineLimit(1)
                    .minimumScaleFactor(0.6)
                    .opacity(0.9)
            }
        }
    }
}

private struct WeekStats: View {
    let week: WorkoutShareStats.Week
    let tint: OverlayTint

    var body: some View {
        Text(week.target.map { "\(week.done)/\($0) \(week.label)" } ?? "\(week.done) \(week.label)")
            .font(OverlayFont.headline)
            .monospacedDigit()
        HStack(spacing: 0) {
            ForEach(week.days) { day in
                VStack(spacing: 14) {
                    Text(day.short)
                        .font(OverlayFont.caption)
                    Circle()
                        .fill(day.strength ? tint.color : .clear)
                        .strokeBorder(tint.color, lineWidth: 4)
                        .frame(width: 36, height: 36)
                }
                .opacity(day.timing == .future ? 0.4 : 1)
                .frame(maxWidth: .infinity)
            }
        }
    }
}
