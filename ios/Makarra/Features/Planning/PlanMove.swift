import Foundation

/// Why a single unit cannot move to a day. The server checks the same rules; this keeps the
/// picker from offering a day the request would refuse.
enum PlanMoveProblem: Equatable, Sendable {
    case beforeToday
    case outsideWeek
    case sameSeriesOnDay(String)
    case overtakesNext(String)
}

/// The one-off move of a plan to another day of the shown week: within the week, from today on,
/// never past the next unit of the same Trainingsplan, and never onto another unit of the same
/// series. Two independent units may share a day.
struct PlanMove: Equatable, Sendable {
    let plan: Plan
    let today: CalendarDate
    let week: PlanWeek
    /// The open plans of the shown week.
    let plans: [Plan]

    /// The series a plan belongs to: a Trainingsplan run, a routine, or the plan itself.
    static func seriesKey(_ plan: Plan) -> String {
        if let runID = plan.programRunID { return "run:" + runID }
        if let requestID = plan.clientRequestID, requestID.hasPrefix("routine:") {
            return requestID.split(separator: ":").prefix(2).joined(separator: ":")
        }
        return "plan:" + plan.id
    }

    var earliest: CalendarDate { max(today, week.start) }
    var latest: CalendarDate { week.end }

    /// The days the picker may offer, the current day included.
    var days: [CalendarDate] {
        (0...6).compactMap { offset in
            guard let day = earliest.adding(days: offset), day <= latest else { return nil }
            return day
        }
    }

    func problem(for target: CalendarDate) -> PlanMoveProblem? {
        if target < today { return .beforeToday }
        if !week.contains(target) { return .outsideWeek }
        let key = Self.seriesKey(plan)
        if let other = plans.first(where: { $0.id != plan.id && $0.status == .planned && $0.plannedOn == target && Self.seriesKey($0) == key }) {
            return .sameSeriesOnDay(other.title)
        }
        if plan.programSession != nil, let later = nextHigherSession {
            if target >= later.plannedOn { return .overtakesNext(later.title) }
        }
        return nil
    }

    /// The first open plan of the same run with a higher session number.
    private var nextHigherSession: Plan? {
        guard let session = plan.programSession else { return nil }
        return plans
            .filter { $0.status == .planned && $0.programRunID == plan.programRunID && ($0.programSession ?? -1) > session }
            .min { $0.plannedOn < $1.plannedOn }
    }

    /// "Mi, 13. → Do, 14." for the sheet's summary.
    func summary(to target: CalendarDate) -> String {
        "\(plan.plannedOn.name(.abbreviated)) → \(target.name(.abbreviated))"
    }
}
