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
    @Nullable var durationS: Int?
    @Nullable var distanceM: Int?
    @Nullable var level: Int?
    @OrAbsent var warmup: Bool = false

    enum CodingKeys: String, CodingKey {
        case id
        case setNumber = "set_number"
        case reps
        case weightKg = "weight_kg"
        case restSeconds = "rest_seconds"
        case durationS = "duration_s"
        case distanceM = "distance_m"
        case level
        case warmup
    }

    /// The target interval of a cardio set, nil for a strength set.
    var cardio: CardioInterval? {
        durationS.map { CardioInterval(durationS: $0, level: level, distanceM: distanceM) }
    }
}

struct PlanExercise: Codable, Sendable, Equatable, Identifiable {
    let id: String
    let exerciseID: String
    let exerciseName: String
    @Nullable var exerciseNameDE: String?
    /// The name in the app language (ADR-019); nil from a Worker that predates it.
    var exerciseDisplayName: String? = nil
    let position: Int
    @Nullable var notes: String?
    /// Same number as adjacent entries: one superset (ADR-012); nil from a Worker that predates it.
    @OrAbsent var superset: Int? = nil
    @OrAbsent var warmupSets: [PlanSet] = []
    /// Work sets only.
    let sets: [PlanSet]
    /// A plain optional: a Worker before ADR-016 does not send it.
    let exerciseMeasureRaw: String?
    /// A plain optional: a Worker before ADR-029 does not send it; nil on catalog rows.
    let exerciseEquipmentRaw: String?

    enum CodingKeys: String, CodingKey {
        case id
        case exerciseID = "exercise_id"
        case exerciseName = "exercise_name"
        case exerciseNameDE = "exercise_name_de"
        case exerciseDisplayName = "exercise_display_name"
        case position
        case notes
        case superset
        case warmupSets = "warmup_sets"
        case sets
        case exerciseMeasureRaw = "exercise_measure"
        case exerciseEquipmentRaw = "exercise_equipment"
    }

    var displayName: String { ExerciseName.shown(display: exerciseDisplayName, german: exerciseNameDE, english: exerciseName) }

    /// A time exercise: `durationS` of each set is the target hold (ADR-016).
    var isTimed: Bool { ExerciseMeasure(raw: exerciseMeasureRaw) == .time }

    /// Barbell plate hints apply only to a barbell exercise (ADR-029).
    var equipment: ExerciseEquipment? { exerciseEquipmentRaw.flatMap(ExerciseEquipment.init(rawValue:)) }

    /// "3 × 8 · 60 kg" when every set matches, otherwise just the set count. A cardio warm-up
    /// reads "5:00 · Stufe 3", intervals "4 × 1:00", holds "3 × 30 s".
    var setsSummary: String {
        guard let first = sets.first else { return "" }
        if isTimed {
            let same = sets.allSatisfy { $0.durationS == first.durationS && $0.weightKg == first.weightKg }
            guard same, let seconds = first.durationS else { return String(localized: "\(sets.count) Sätze") }
            return "\(sets.count) × " + HoldFormat.hold(seconds: seconds, weightKg: first.weightKg)
        }
        if let interval = first.cardio {
            let same = sets.allSatisfy { $0.cardio == interval }
            guard same else { return String(localized: "\(sets.count) Intervalle") }
            return sets.count == 1 ? CardioFormat.interval(interval) : "\(sets.count) × " + CardioFormat.interval(interval)
        }
        let sameReps = sets.allSatisfy { $0.reps == first.reps }
        let sameWeight = sets.allSatisfy { $0.weightKg == first.weightKg }
        var parts = [sameReps ? "\(sets.count) × \(first.reps)" : String(localized: "\(sets.count) Sätze")]
        if sameWeight, let weight = first.weightKg {
            parts.append(String(localized: "\(weight.formatted()) kg"))
        }
        return parts.joined(separator: " · ")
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
    /// Set on plans a Trainingsplan created. Plain optionals: a Worker before ADR-010 omits them.
    var programRunID: String? = nil
    var programSession: Int? = nil
    var createdByName: String? = nil
    /// The series slot that created the plan (plan-editing contract); nil from an older Worker.
    var origin: PlanSeriesOrigin? = nil
    /// A unit started on some device; protected from move, edit and delete.
    var startedAt: Date? = nil
    var cancelledAt: Date? = nil
    /// A moved or exercise-edited unit; series keep it.
    var editedAt: Date? = nil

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
        case programRunID = "program_run_id"
        case programSession = "program_session"
        case createdByName = "created_by_name"
        case origin
        case startedAt = "started_at"
        case cancelledAt = "cancelled_at"
        case editedAt = "edited_at"
    }

    /// The notes to show. A plan a routine created carries the fixed German word "Routine"
    /// (src/db/routines.ts) and a `routine:` request id; that word shows in the device language (#52).
    var displayNotes: String? {
        guard let notes else { return nil }
        let fromRoutine = notes == "Routine" && clientRequestID?.hasPrefix("routine:") == true
        return fromRoutine ? String(localized: "Routine") : notes
    }
}

struct PlanList: Codable, Sendable, Equatable {
    let plans: [Plan]
}

/// `PATCH /api/plans/:id` after a finished workout.
private struct PlanCompletion: Encodable {
    let status: PlanStatus
    let sessionID: String
    /// Occupied only after a swap (issue #276); omitted keeps the old request shape.
    let swappedExerciseIDs: [String]?

    enum CodingKeys: String, CodingKey {
        case status
        case sessionID = "session_id"
        case swappedExerciseIDs = "swapped_exercise_ids"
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
    static func completePlan(id: String, sessionID: String, swappedExerciseIDs: [String] = []) throws(UnencodableBody) -> Self {
        let body = PlanCompletion(
            status: .done, sessionID: sessionID, swappedExerciseIDs: swappedExerciseIDs.isEmpty ? nil : swappedExerciseIDs
        )
        return Endpoint(.patch, ["api", "plans", id], body: try MakarraJSON.encode(body))
    }

    static func skipPlan(id: String) throws(UnencodableBody) -> Self {
        Endpoint(.patch, ["api", "plans", id], body: try MakarraJSON.encode(PlanSkip(status: .skipped)))
    }
}

extension Endpoint where Response == Deleted {
    static func deletePlan(id: String) -> Self { Endpoint(.delete, ["api", "plans", id]) }
}

extension CalendarDate {
    /// The time zone of the backend's calendar days; date pickers show and save the same day (#32).
    static let berlin = TimeZone(identifier: "Europe/Berlin") ?? .current

    /// The calendar date in Berlin, the day the backend counts weeks and plans by.
    static func today(now: Date, timeZone: TimeZone = CalendarDate.berlin) -> CalendarDate? {
        #if DEBUG
        // The demo and screenshot runs can pin a weekday; a normal Debug or Release launch
        // never sets this variable and keeps the real day.
        if let pinned = ProcessInfo.processInfo.environment["MAKARRA_DEMO_TODAY"], let day = CalendarDate(pinned) {
            return day
        }
        #endif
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
