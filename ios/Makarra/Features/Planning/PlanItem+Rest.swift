import Foundation

/// Rest per exercise (ADR-009): one value for the work sets of a strength item. Warm-ups keep theirs.
extension PlanItem {
    static let restRange = 0...900
    static let restStep = 15

    var restSeconds: Int {
        get {
            switch targets {
            case .strength(let lifts): lifts.first?.restSeconds ?? Self.defaultRest
            case .hold(let holds): holds.first?.restSeconds ?? Self.defaultRest
            case .cardio: 0
            }
        }
        set {
            let clamped = min(max(newValue, Self.restRange.lowerBound), Self.restRange.upperBound)
            switch targets {
            case .strength(var lifts):
                for index in lifts.indices { lifts[index].restSeconds = clamped }
                setTargets(.strength(lifts))
            case .hold(var holds):
                for index in holds.indices { holds[index].restSeconds = clamped }
                setTargets(.hold(holds))
            case .cardio: return
            }
        }
    }
}
