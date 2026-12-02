import Foundation

// `Plan` and its parts from openapi.json. A coach agent writes plans ahead of time; the app works
// through them and links the finished strength session.

enum PlanStatus: String, Codable, Sendable, CaseIterable {
    case planned
    case done
    case skipped
}

struct PlanSet: Codable, Sendable, Equatable, Identifiable {
    let id: String
    let setNumber: Int
    let reps: Int
    @Nullable var weightKg: Double?
    let restSeconds: Int

    enum CodingKeys: String, CodingKey {
        case id
        case setNumber = "set_number"
        case reps
        case weightKg = "weight_kg"
        case restSeconds = "rest_seconds"
    }
}

struct PlanExercise: Codable, Sendable, Equatable, Identifiable {
    let id: String
    let exerciseID: String
    let exerciseName: String
    @Nullable var exerciseNameDE: String?
    let position: Int
    @Nullable var notes: String?
    let sets: [PlanSet]

    enum CodingKeys: String, CodingKey {
        case id
        case exerciseID = "exercise_id"
        case exerciseName = "exercise_name"
        case exerciseNameDE = "exercise_name_de"
        case position
        case notes
        case sets
    }

    var displayName: String { exerciseNameDE ?? exerciseName }

    /// "3 × 8 · 60 kg" when every set matches, otherwise just the set count.
    var setsSummary: String {
        guard let first = sets.first else { return "" }
        let sameReps = sets.allSatisfy { $0.reps == first.reps }
        let sameWeight = sets.allSatisfy { $0.weightKg == first.weightKg }
        var text = sameReps ? "\(sets.count) × \(first.reps)" : "\(sets.count) Sätze"
        if sameWeight, let weight = first.weightKg {
            text += " · \(weight.formatted()) kg"
        }
        return text
    }
}

struct Plan: Codable, Sendable, Equatable, Identifiable {
    let id: String
    @Nullable var clientRequestID: String?
    let plannedOn: CalendarDate
    let title: String
    @Nullable var notes: String?
    let status: PlanStatus
    @Nullable var sessionID: String?
    let exercises: [PlanExercise]
    let createdAt: Date
    let updatedAt: Date

    enum CodingKeys: String, CodingKey {
        case id
        case clientRequestID = "client_request_id"
        case plannedOn = "planned_on"
        case title
        case notes
        case status
        case sessionID = "session_id"
        case exercises
        case createdAt = "created_at"
        case updatedAt = "updated_at"
    }
}

struct PlanList: Codable, Sendable, Equatable {
    let plans: [Plan]
}

/// `PATCH /api/plans/:id` after a finished workout.
private struct PlanCompletion: Encodable {
    let status: PlanStatus
    let sessionID: String

    enum CodingKeys: String, CodingKey {
        case status
        case sessionID = "session_id"
    }
}

extension Endpoint where Response == PlanList {
    /// Both bounds are inclusive.
    static func plans(from: CalendarDate, to: CalendarDate) -> Self {
        Endpoint(.get, ["api", "plans"], query: [
            URLQueryItem(name: "from", value: from.description),
            URLQueryItem(name: "to", value: to.description),
        ])
    }
}

/// `PATCH /api/plans/:id` when a plan is skipped.
private struct PlanSkip: Encodable {
    let status: PlanStatus
}

extension Endpoint where Response == Plan {
    static func completePlan(id: String, sessionID: String) throws(UnencodableBody) -> Self {
        Endpoint(.patch, ["api", "plans", id], body: try MakarraJSON.encode(PlanCompletion(status: .done, sessionID: sessionID)))
    }

    static func skipPlan(id: String) throws(UnencodableBody) -> Self {
        Endpoint(.patch, ["api", "plans", id], body: try MakarraJSON.encode(PlanSkip(status: .skipped)))
    }
}

extension Endpoint where Response == Deleted {
    static func deletePlan(id: String) -> Self { Endpoint(.delete, ["api", "plans", id]) }
}

extension CalendarDate {
    /// The calendar date in Berlin, the day the backend counts weeks and plans by.
    static func today(now: Date, timeZone: TimeZone = TimeZone(identifier: "Europe/Berlin") ?? .current) -> CalendarDate? {
        var calendar = Calendar(identifier: .gregorian)
        calendar.timeZone = timeZone
        let parts = calendar.dateComponents([.year, .month, .day], from: now)
        guard let year = parts.year, let month = parts.month, let day = parts.day else { return nil }
        return CalendarDate(year: year, month: month, day: day)
    }

    func adding(days: Int) -> CalendarDate? {
        var calendar = Calendar(identifier: .gregorian)
        calendar.timeZone = TimeZone(identifier: "UTC") ?? .current
        guard let start = calendar.date(from: DateComponents(year: year, month: month, day: day)),
              let shifted = calendar.date(byAdding: .day, value: days, to: start)
        else { return nil }
        let parts = calendar.dateComponents([.year, .month, .day], from: shifted)
        guard let newYear = parts.year, let newMonth = parts.month, let newDay = parts.day else { return nil }
        return CalendarDate(year: newYear, month: newMonth, day: newDay)
    }
}
