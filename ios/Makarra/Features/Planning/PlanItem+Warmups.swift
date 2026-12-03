import Foundation

/// The warm-up part of a planned strength exercise (ADR-009).
extension PlanItem {
    /// "20 × 10 · 40 × 5", or empty without warm-ups.
    var warmupSummary: String {
        warmups.map { lift in
            let weight = lift.weightKg.map { $0.formatted() } ?? "–"
            return "\(weight) × \(lift.reps)"
        }
        .joined(separator: " · ")
    }

    /// The ramp to this item's weight, or nothing without one above the bar.
    var suggestedWarmups: [Lift] {
        WarmupRamp.sets(workingKg: weightKg).map { Lift(reps: $0.reps, weightKg: $0.weightKg, restSeconds: WarmupRamp.restSeconds) }
    }
}
