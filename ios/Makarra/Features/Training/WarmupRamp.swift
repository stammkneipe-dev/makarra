import Foundation

/// The suggested warm-up before a work weight (ADR-009): the empty bar for 10, then 50, 70 and 85 %
/// of the work weight for 5, 3 and 1, each rounded to 2.5 kg. It always climbs and never reaches
/// the work weight; steps that would not are left out.
enum WarmupRamp {
    struct Step: Equatable, Sendable {
        let reps: Int
        let weightKg: Double
    }

    static let barKg = 20.0
    static let stepKg = 2.5
    static let restSeconds = 60
    /// `nil` is the bar.
    static let steps: [(fraction: Double?, reps: Int)] = [(nil, 10), (0.5, 5), (0.7, 3), (0.85, 1)]

    /// Target sets before a work set of `workingKg`; none without a weight or at most the bar.
    static func sets(workingKg: Double?) -> [Step] {
        guard let workingKg, workingKg > barKg else { return [] }
        var ramp: [Step] = []
        for step in steps {
            let weight = step.fraction.map { rounded($0 * workingKg) } ?? barKg
            let previous = ramp.last?.weightKg ?? 0
            guard weight >= barKg, weight < workingKg, weight > previous else { continue }
            ramp.append(Step(reps: step.reps, weightKg: weight))
        }
        return ramp
    }

    private static func rounded(_ kg: Double) -> Double {
        (kg / stepKg).rounded(.toNearestOrAwayFromZero) * stepKg
    }
}

/// "Aufwärmsätze vorschlagen" in Settings → Training. Off by default: the ramp assumes a barbell,
/// and the catalog does not say which exercise uses one.
enum WarmupPreference {
    static let key = "suggestWarmups"
    static let defaultOn = false

    static func isOn(in defaults: UserDefaults = .standard) -> Bool {
        defaults.object(forKey: key) as? Bool ?? defaultOn
    }
}
