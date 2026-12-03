import Foundation

/// Rest per exercise (ADR-009): one value for the work sets of a strength item. Warm-ups keep theirs.
extension PlanItem {
    static let restRange = 0...900
    static let restStep = 15

    var restSeconds: Int {
        get { if case .strength(let lifts) = targets { lifts.first?.restSeconds ?? Self.defaultRest } else { 0 } }
        set {
            guard case .strength(var lifts) = targets else { return }
            let clamped = min(max(newValue, Self.restRange.lowerBound), Self.restRange.upperBound)
            for index in lifts.indices { lifts[index].restSeconds = clamped }
            setTargets(.strength(lifts))
        }
    }
}
