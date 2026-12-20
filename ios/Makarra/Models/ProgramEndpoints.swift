import Foundation

// Routes and request bodies for Trainingspläne (ADR-010, openapi.json).

struct StartWeight: Encodable, Sendable, Equatable {
    let exerciseID: String
    /// Per dumbbell for dumbbell exercises.
    let weightKg: Double

    enum CodingKeys: String, CodingKey {
        case exerciseID = "exercise_id"
        case weightKg = "weight_kg"
    }
}

/// `POST /api/program-runs`: exactly one of a program or a run to repeat.
struct NewProgramRunBody: Encodable, Sendable, Equatable {
    enum Source: Sendable, Equatable {
        case program(id: String)
        case repeating(runID: String)
    }

    let clientRequestID: String
    let source: Source
    let weekdays: [Weekday]
    let progressive: Bool
    /// Missing exercises take the last session's heaviest set, else the first session's.
    let startWeights: [StartWeight]
    let replace: Bool

    private enum CodingKeys: String, CodingKey {
        case clientRequestID = "client_request_id"
        case programID = "program_id"
        case repeatOf = "repeat_of"
        case weekdays
        case progressive
        case startWeights = "start_weights"
        case replace
    }

    func encode(to encoder: any Encoder) throws {
        var container = encoder.container(keyedBy: CodingKeys.self)
        try container.encode(clientRequestID, forKey: .clientRequestID)
        switch source {
        case .program(let id): try container.encode(id, forKey: .programID)
        case .repeating(let runID): try container.encode(runID, forKey: .repeatOf)
        }
        try container.encode(weekdays, forKey: .weekdays)
        try container.encode(progressive, forKey: .progressive)
        if !startWeights.isEmpty { try container.encode(startWeights, forKey: .startWeights) }
        if replace { try container.encode(true, forKey: .replace) }
    }
}

/// `PATCH /api/program-runs/:id`, one change at a time.
enum ProgramRunPatch: Encodable, Sendable, Equatable {
    case weekdays([Weekday])
    case progressive(Bool)
    case end
    case dismiss

    private enum CodingKeys: String, CodingKey {
        case weekdays
        case progressive
        case status
        case dismissed
    }

    func encode(to encoder: any Encoder) throws {
        var container = encoder.container(keyedBy: CodingKeys.self)
        switch self {
        case .weekdays(let days): try container.encode(days.sorted(), forKey: .weekdays)
        case .progressive(let on): try container.encode(on, forKey: .progressive)
        case .end: try container.encode("ended", forKey: .status)
        case .dismiss: try container.encode(true, forKey: .dismissed)
        }
    }
}

/// `POST /api/programs` from own templates. The server copies each template and sets default rules.
struct NewProgramBody: Encodable, Sendable, Equatable {
    struct Workout: Encodable, Sendable, Equatable {
        let title: String
        let templateID: String

        enum CodingKeys: String, CodingKey {
            case title
            case templateID = "template_id"
        }
    }

    let clientRequestID: String
    let title: String
    let sessionsPerWeek: Int
    let weeks: Int
    let deloadWeek: Int?
    let workouts: [Workout]

    enum CodingKeys: String, CodingKey {
        case clientRequestID = "client_request_id"
        case title
        case sessionsPerWeek = "sessions_per_week"
        case weeks
        case deloadWeek = "deload_week"
        case workouts
    }

    func encode(to encoder: any Encoder) throws {
        var container = encoder.container(keyedBy: CodingKeys.self)
        try container.encode(clientRequestID, forKey: .clientRequestID)
        try container.encode(title, forKey: .title)
        try container.encode(sessionsPerWeek, forKey: .sessionsPerWeek)
        try container.encode(weeks, forKey: .weeks)
        try container.encode(deloadWeek, forKey: .deloadWeek)
        try container.encode(workouts, forKey: .workouts)
    }
}

private struct NextPlanBody: Encodable {
    let plannedOn: CalendarDate

    enum CodingKeys: String, CodingKey {
        case plannedOn = "planned_on"
    }
}

/// A built-in single workout (ADR-037). Extra fields are ignored; the list is what `gym=active` filters.
struct ReadyWorkoutSummary: Decodable, Sendable, Equatable, Identifiable {
    let id: String
    let displayTitle: String

    enum CodingKeys: String, CodingKey {
        case id
        case displayTitle = "display_title"
    }
}

struct ReadyWorkoutList: Decodable, Sendable, Equatable {
    let readyWorkouts: [ReadyWorkoutSummary]

    enum CodingKeys: String, CodingKey {
        case readyWorkouts = "ready_workouts"
    }
}

extension Endpoint where Response == ProgramList {
    static var programs: Self { Endpoint(.get, ["api", "programs"]) }
}

extension Endpoint where Response == ReadyWorkoutList {
    /// No `gym` query when no gym is configured, so the list stays the old unfiltered one.
    static func readyWorkouts(gymActive: Bool) -> Self {
        Endpoint(.get, ["api", "ready-workouts"], query: GymActiveQuery.items(active: gymActive))
    }
}

extension Endpoint where Response == Program {
    static func program(id: String) -> Self { Endpoint(.get, ["api", "programs", id]) }

    /// `201` on create, `200` on a replayed `client_request_id`.
    static func createProgram(_ body: NewProgramBody) throws(UnencodableBody) -> Self {
        Endpoint(.post, ["api", "programs"], body: try MakarraJSON.encode(body))
    }
}

extension Endpoint where Response == CurrentProgramRun {
    /// The active run, else a completed one whose summary is not closed yet.
    static var currentProgramRun: Self { Endpoint(.get, ["api", "program-runs", "current"]) }
}

extension Endpoint where Response == ProgramRun {
    /// `409` with `details.id` of the running run unless `replace` is set.
    static func startProgramRun(_ body: NewProgramRunBody) throws(UnencodableBody) -> Self {
        Endpoint(.post, ["api", "program-runs"], body: try MakarraJSON.encode(body))
    }

    static func updateProgramRun(id: String, _ patch: ProgramRunPatch) throws(UnencodableBody) -> Self {
        Endpoint(.patch, ["api", "program-runs", id], body: try MakarraJSON.encode(patch))
    }
}

extension Endpoint where Response == Plan {
    /// The run's open plan on that day, or a new one for the next session.
    static func nextProgramPlan(runID: String, on day: CalendarDate) throws(UnencodableBody) -> Self {
        Endpoint(.post, ["api", "program-runs", runID, "next-plan"], body: try MakarraJSON.encode(NextPlanBody(plannedOn: day)))
    }
}

extension Endpoint where Response == Deleted {
    static func deleteProgram(id: String) -> Self { Endpoint(.delete, ["api", "programs", id]) }
}

struct ProgramRunList: Codable, Sendable, Equatable {
    let runs: [ProgramRun]
}

extension Endpoint where Response == ProgramRunList {
    /// Newest first.
    static var programRuns: Self { Endpoint(.get, ["api", "program-runs"]) }
}
