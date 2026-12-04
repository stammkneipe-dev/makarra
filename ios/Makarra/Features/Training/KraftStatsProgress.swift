import Foundation

/// Pure helpers for the progression list: one row per exercise trained in the window.
extension KraftStats {
    /// How the latest session's best set compares with the earliest one in the window.
    enum Trend: Sendable, Equatable {
        case up
        case flat
        case down

        var symbol: String {
            switch self {
            case .up: "arrow.up"
            case .flat: "arrow.right"
            case .down: "arrow.down"
            }
        }

        var label: String {
            switch self {
            case .up: "steigend"
            case .flat: "gleich"
            case .down: "fallend"
            }
        }
    }

    /// Rows shown before "Alle anzeigen".
    static let progressRowsShown = 6

    /// Up on a longer hold, a heavier best set, or the same weight for more reps; down on less.
    /// A single session in the window has nothing to compare and stays flat.
    static func trend(_ progress: ExerciseProgress) -> Trend {
        guard let first = progress.firstBestInWindow else { return .flat }
        let last = progress.lastBest
        if let held = last.durationS, let before = first.durationS, held != before {
            return held > before ? .up : .down
        }
        if last.weightKg > first.weightKg || (last.weightKg == first.weightKg && last.reps > first.reps) {
            return .up
        }
        return last.weightKg < first.weightKg ? .down : .flat
    }

    /// "zuletzt 62,5 kg × 8"; a bodyweight set without load reads "zuletzt 10 WH", a hold "zuletzt 45 s".
    static func lastLift(_ progress: ExerciseProgress, locale: Locale = .current) -> String {
        let best = progress.lastBest
        if let held = best.durationS {
            return String(localized: "zuletzt \(HoldFormat.hold(seconds: held, weightKg: best.weightKg, locale: locale))")
        }
        guard best.weightKg > 0 else { return String(localized: "zuletzt \(best.reps) WH") }
        let weight = best.weightKg.formatted(.number.precision(.fractionLength(0...2)).grouping(.never).locale(locale))
        return String(localized: "zuletzt \(weight) kg × \(best.reps)")
    }

    /// The first `progressRowsShown` rows unless all are wanted.
    static func visibleProgress(_ rows: [ExerciseProgress], showAll: Bool) -> [ExerciseProgress] {
        showAll ? rows : Array(rows.prefix(progressRowsShown))
    }
}
